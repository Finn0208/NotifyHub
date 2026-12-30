package com.notifyhub.message;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.notifyhub.common.ApiException;
import com.notifyhub.common.ApiFieldError;
import com.notifyhub.common.CurrentUser;
import com.notifyhub.common.CurrentUserProvider;
import com.notifyhub.common.ErrorCode;
import com.notifyhub.common.PageResponse;
import com.notifyhub.common.TimeRange;
import com.notifyhub.quota.QuotaService;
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
class MessageService {

	private final MessageRepository messages;

	private final MessageAttemptRepository attempts;

	private final TemplateService templates;

	private final QuotaService quota;

	private final CurrentUserProvider currentUserProvider;

	private final Clock clock;

	private final TransactionTemplate transaction;

	MessageService(MessageRepository messages, MessageAttemptRepository attempts, TemplateService templates,
			QuotaService quota, CurrentUserProvider currentUserProvider, Clock clock,
			PlatformTransactionManager transactionManager) {
		this.messages = messages;
		this.attempts = attempts;
		this.templates = templates;
		this.quota = quota;
		this.currentUserProvider = currentUserProvider;
		this.clock = clock;
		this.transaction = new TransactionTemplate(transactionManager);
	}

	/**
	 * 不可加上 {@code @Transactional}：同時重送時，後到者會因唯一索引而復原，須在新的交易讀取原訊息。
	 */
	MessageResponse send(String idempotencyKey, SendMessageRequest request) {
		CurrentUser user = currentUserProvider.currentUser();
		String hash = request.hash();
		try {
			// 先查 key 再檢查模板，模板封存後重送仍能取得原訊息
			return transaction.execute(status -> findReplay(user, idempotencyKey, hash)
				.orElseGet(() -> create(user, idempotencyKey, hash, request)));
		}
		catch (DataIntegrityViolationException ex) {
			String message = ex.getMostSpecificCause().getMessage();
			if (message == null || !message.contains("uq_messages_idempotency")) {
				throw ex;
			}
			return transaction.execute(status -> findReplay(user, idempotencyKey, hash)).orElseThrow(() -> ex);
		}
	}

	@Transactional(readOnly = true)
	PageResponse<MessageResponse> list(MessageStatus status, String phone, Long batchId, Instant from, Instant to,
			int page, int size) {
		TimeRange range = TimeRange.of(from, to);
		Set<MessageStatus> statuses = status == null ? EnumSet.allOf(MessageStatus.class) : EnumSet.of(status);
		String phonePattern = phone == null ? "%" : normalize(phone, ErrorCode.VALIDATION_FAILED);
		Sort newestFirst = Sort.by(Sort.Direction.DESC, "createdAt", "id");
		return PageResponse.of(messages.search(organizationId(), statuses, phonePattern, batchId, range.from(),
				range.to(), PageRequest.of(page, size, newestFirst)), MessageResponse::from);
	}

	@Transactional(readOnly = true)
	MessageDetailResponse get(long id) {
		return detail(find(id));
	}

	@Transactional
	MessageDetailResponse cancel(long id) {
		CurrentUser user = currentUserProvider.currentUser();
		// 先更新再讀取：讀取後才更新的話，持久化內容會留著舊狀態
		int updated = messages.cancel(id, user.organizationId(), clock.instant());
		Message message = find(id);
		if (updated == 0) {
			throw new ApiException(ErrorCode.INVALID_STATE);
		}
		quota.release(user.organizationId(), id, message.getSegments(), user.memberId());
		return detail(message);
	}

	/** 額度不足時整個交易復原，訊息維持 FAILED。 */
	@Transactional
	MessageDetailResponse retry(long id) {
		CurrentUser user = currentUserProvider.currentUser();
		// 與 cancel 相同，先更新再讀取
		int updated = messages.retry(id, user.organizationId(), Message.ATTEMPTS_PER_ROUND, clock.instant());
		Message message = find(id);
		if (updated == 0) {
			throw new ApiException(ErrorCode.INVALID_STATE);
		}
		quota.reserve(user.organizationId(), id, message.getSegments(), user.memberId());
		return detail(message);
	}

	private MessageDetailResponse detail(Message message) {
		return MessageDetailResponse.from(message, attempts.findByMessageIdOrderByAttemptNo(message.getId()));
	}

	private Optional<MessageResponse> findReplay(CurrentUser user, String idempotencyKey, String hash) {
		return messages.findByOrganizationIdAndIdempotencyKey(user.organizationId(), idempotencyKey).map(existing -> {
			if (!existing.getRequestHash().equals(hash)) {
				throw new ApiException(ErrorCode.IDEMPOTENCY_CONFLICT);
			}
			return MessageResponse.from(existing);
		});
	}

	private MessageResponse create(CurrentUser user, String idempotencyKey, String hash, SendMessageRequest request) {
		Instant now = clock.instant();
		RequestValues.requireValidSchedule(request.scheduledAt(), now);
		String phone = normalize(request.phone(), ErrorCode.INVALID_RECIPIENTS);
		RenderedContent rendered = templates.renderActive(request.templateId(), request.variables());
		Message message = messages.saveAndFlush(new Message(user.organizationId(), request.templateId(), phone,
				rendered, request.scheduledAt(), idempotencyKey, hash, user.memberId(), now));
		quota.reserve(user.organizationId(), message.getId(), message.getSegments(), user.memberId());
		return MessageResponse.from(message);
	}

	private Message find(long id) {
		return messages.findByIdAndOrganizationId(id, organizationId())
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private long organizationId() {
		return currentUserProvider.currentUser().organizationId();
	}

	private static String normalize(String phone, ErrorCode code) {
		return PhoneNumber.normalize(phone)
			.orElseThrow(() -> new ApiException(code,
					List.of(new ApiFieldError("phone", PhoneNumber.FORMAT_MESSAGE))));
	}

}
