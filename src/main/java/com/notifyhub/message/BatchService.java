package com.notifyhub.message;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.notifyhub.common.ApiException;
import com.notifyhub.common.ApiFieldError;
import com.notifyhub.common.CurrentUser;
import com.notifyhub.common.CurrentUserProvider;
import com.notifyhub.common.ErrorCode;
import com.notifyhub.common.PageResponse;
import com.notifyhub.quota.MessagePoints;
import com.notifyhub.quota.QuotaService;
import com.notifyhub.template.ActiveTemplate;
import com.notifyhub.template.RenderedContent;
import com.notifyhub.template.TemplateService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class BatchService {

	private final MessageBatchRepository batches;

	private final MessageRepository messages;

	private final MessageBulkRepository bulkMessages;

	private final TemplateService templates;

	private final QuotaService quota;

	private final CurrentUserProvider currentUserProvider;

	private final Clock clock;

	private final TransactionTemplate transaction;

	BatchService(MessageBatchRepository batches, MessageRepository messages, MessageBulkRepository bulkMessages,
			TemplateService templates, QuotaService quota, CurrentUserProvider currentUserProvider, Clock clock,
			PlatformTransactionManager transactionManager) {
		this.batches = batches;
		this.messages = messages;
		this.bulkMessages = bulkMessages;
		this.templates = templates;
		this.quota = quota;
		this.currentUserProvider = currentUserProvider;
		this.clock = clock;
		this.transaction = new TransactionTemplate(transactionManager);
	}

	/** 不可加上 {@code @Transactional}，理由與 {@link MessageService#send} 相同。 */
	CreateBatchResponse create(String idempotencyKey, CreateBatchRequest request) {
		CurrentUser user = currentUserProvider.currentUser();
		String hash = request.hash();
		try {
			return transaction.execute(status -> findReplay(user, idempotencyKey, hash)
				.orElseGet(() -> create(user, idempotencyKey, hash, request)));
		}
		catch (DataIntegrityViolationException ex) {
			String message = ex.getMostSpecificCause().getMessage();
			if (message == null || !message.contains("uq_batches_idempotency")) {
				throw ex;
			}
			return transaction.execute(status -> findReplay(user, idempotencyKey, hash)).orElseThrow(() -> ex);
		}
	}

	@Transactional(readOnly = true)
	PageResponse<BatchResponse> list(int page, int size) {
		Sort newestFirst = Sort.by(Sort.Direction.DESC, "createdAt", "id");
		return PageResponse.of(batches.findByOrganizationId(currentUserProvider.currentUser().organizationId(),
				PageRequest.of(page, size, newestFirst)), BatchResponse::from);
	}

	@Transactional(readOnly = true)
	BatchDetailResponse get(long id) {
		return detail(id, currentUserProvider.currentUser().organizationId());
	}

	/** 沒有可取消的訊息時整個交易復原，不會留下 cancelledAt。 */
	@Transactional
	BatchDetailResponse cancel(long id) {
		CurrentUser user = currentUserProvider.currentUser();
		Instant now = clock.instant();
		if (batches.markCancelledAndLock(id, user.organizationId(), now) == 0) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		List<MessagePoints> cancelled = bulkMessages.cancelBatch(id, user.organizationId(), now);
		if (cancelled.isEmpty()) {
			throw new ApiException(ErrorCode.INVALID_STATE);
		}
		quota.releaseAll(user.organizationId(), cancelled, user.memberId());
		return detail(id, user.organizationId());
	}

	private Optional<CreateBatchResponse> findReplay(CurrentUser user, String idempotencyKey, String hash) {
		return batches.findByOrganizationIdAndIdempotencyKey(user.organizationId(), idempotencyKey).map(existing -> {
			if (!existing.getRequestHash().equals(hash)) {
				throw new ApiException(ErrorCode.IDEMPOTENCY_CONFLICT);
			}
			return new CreateBatchResponse(existing.getId(), existing.getTotalCount(),
					messages.sumSegmentsByBatch(existing.getId(), user.organizationId()));
		});
	}

	private CreateBatchResponse create(CurrentUser user, String idempotencyKey, String hash,
			CreateBatchRequest request) {
		Instant now = clock.instant();
		RequestValues.requireValidSchedule(request.scheduledAt(), now);
		List<BatchMessage> validated = validate(templates.getActive(request.templateId()), request.recipients());
		MessageBatch batch = batches
			.saveAndFlush(new MessageBatch(user.organizationId(), request, idempotencyKey, hash, user.memberId(), now));
		List<MessagePoints> inserted = bulkMessages.insertAll(batch, validated);
		quota.reserveAll(user.organizationId(), inserted, user.memberId());
		return new CreateBatchResponse(batch.getId(), batch.getTotalCount(),
				inserted.stream().mapToLong(MessagePoints::points).sum());
	}

	/** 檢查所有收件人後才一次回傳錯誤。錯誤說明不含號碼。 */
	private static List<BatchMessage> validate(ActiveTemplate template, List<CreateBatchRequest.Recipient> recipients) {
		List<BatchMessage> validated = new ArrayList<>(recipients.size());
		List<ApiFieldError> errors = new ArrayList<>();
		Map<String, Integer> firstIndexes = new HashMap<>();
		boolean onlyTooLong = true;
		for (int i = 0; i < recipients.size(); i++) {
			CreateBatchRequest.Recipient recipient = recipients.get(i);
			String field = "recipients[" + i + "]";
			Optional<String> phone = Optional.ofNullable(recipient.phone()).flatMap(PhoneNumber::normalize);
			// 以正規化後的號碼比對，同一號碼的兩種寫法才會被視為重複
			Integer duplicateOf = phone.isPresent() ? firstIndexes.putIfAbsent(phone.get(), i) : null;
			if (phone.isEmpty()) {
				errors.add(new ApiFieldError(field + ".phone", PhoneNumber.FORMAT_MESSAGE));
				onlyTooLong = false;
			}
			else if (duplicateOf != null) {
				errors.add(new ApiFieldError(field + ".phone", "與 recipients[" + duplicateOf + "] 的號碼重複"));
				onlyTooLong = false;
			}
			try {
				RenderedContent rendered = template.render(recipient.variables());
				phone.ifPresent(value -> validated.add(new BatchMessage(value, rendered)));
			}
			catch (ApiException ex) {
				if (ex.code() == ErrorCode.MESSAGE_TOO_LONG) {
					errors.add(new ApiFieldError(field, ex.code().title()));
				}
				else {
					ex.errors()
						.forEach(error -> errors
							.add(new ApiFieldError(field + "." + error.field(), error.message())));
					onlyTooLong = false;
				}
			}
		}
		if (!errors.isEmpty()) {
			throw new ApiException(onlyTooLong ? ErrorCode.MESSAGE_TOO_LONG : ErrorCode.INVALID_RECIPIENTS, errors);
		}
		return validated;
	}

	private BatchDetailResponse detail(long id, long organizationId) {
		MessageBatch batch = batches.findByIdAndOrganizationId(id, organizationId)
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		return BatchDetailResponse.from(batch, messages.countByStatus(id, organizationId));
	}

}
