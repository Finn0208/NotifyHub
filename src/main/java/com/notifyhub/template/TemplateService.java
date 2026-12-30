package com.notifyhub.template;

import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.notifyhub.common.ApiException;
import com.notifyhub.common.ApiFieldError;
import com.notifyhub.common.CurrentUser;
import com.notifyhub.common.CurrentUserProvider;
import com.notifyhub.common.ErrorCode;
import com.notifyhub.common.PageResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TemplateService {

	private final TemplateRepository templates;

	private final CurrentUserProvider currentUserProvider;

	private final Clock clock;

	TemplateService(TemplateRepository templates, CurrentUserProvider currentUserProvider, Clock clock) {
		this.templates = templates;
		this.currentUserProvider = currentUserProvider;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	PageResponse<TemplateResponse> list(TemplateStatus status, String keyword, int page, int size) {
		Set<TemplateStatus> statuses = status == null ? EnumSet.allOf(TemplateStatus.class) : EnumSet.of(status);
		String pattern = keyword == null ? "%" : "%" + escapeLike(keyword.strip()) + "%";
		return PageResponse.of(templates.search(organizationId(), statuses, pattern,
				PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"))), TemplateResponse::from);
	}

	@Transactional(readOnly = true)
	TemplateResponse get(long id) {
		return TemplateResponse.from(find(id));
	}

	@Transactional
	TemplateResponse create(CreateTemplateRequest request) {
		requireValidContent(request.content());
		CurrentUser user = currentUserProvider.currentUser();
		return save(new Template(user.organizationId(), request.name(), request.content(), user.memberId(),
				clock.instant()));
	}

	@Transactional
	TemplateResponse update(long id, UpdateTemplateRequest request) {
		requireValidContent(request.content());
		Template template = find(id);
		// 先檢查狀態：已封存的模板換成新的 version 重試也不會成功
		template.update(request.name(), request.content(), clock.instant());
		if (template.getVersion() != request.version()) {
			throw new ApiException(ErrorCode.VERSION_CONFLICT);
		}
		return save(template);
	}

	@Transactional
	TemplateResponse activate(long id) {
		Template template = find(id);
		template.activate(clock.instant());
		return save(template);
	}

	@Transactional
	TemplateResponse archive(long id) {
		Template template = find(id);
		template.archive(clock.instant());
		return save(template);
	}

	@Transactional(readOnly = true)
	PreviewResponse preview(long id, PreviewRequest request) {
		RenderedContent rendered = render(new TemplateContent(find(id).getContent()), request.variables(),
				ErrorCode.VALIDATION_FAILED);
		return new PreviewResponse(rendered.content(), rendered.encoding(), rendered.length(), rendered.segments());
	}

	/**
	 * 供發送使用，模板須屬於目前企業且為 ACTIVE。
	 * @throws ApiException 模板不存在、狀態不符、缺少變數（{@link ErrorCode#INVALID_RECIPIENTS}）或內容過長
	 */
	@Transactional(readOnly = true)
	public RenderedContent renderActive(long id, Map<String, String> variables) {
		return getActive(id).render(variables);
	}

	/**
	 * 供批次發送使用，只查詢一次模板。
	 * @throws ApiException 模板不存在或狀態不符
	 */
	@Transactional(readOnly = true)
	public ActiveTemplate getActive(long id) {
		Template template = find(id);
		if (template.getStatus() != TemplateStatus.ACTIVE) {
			throw new ApiException(ErrorCode.INVALID_STATE);
		}
		return new ActiveTemplate(new TemplateContent(template.getContent()));
	}

	static RenderedContent render(TemplateContent content, Map<String, String> variables,
			ErrorCode missingVariableCode) {
		List<ApiFieldError> errors = content.missingVariables(variables)
			.stream()
			.map(name -> new ApiFieldError("variables." + name, "缺少變數或值為空白"))
			.toList();
		if (!errors.isEmpty()) {
			throw new ApiException(missingVariableCode, errors);
		}
		String rendered = content.render(variables);
		SmsSize size = SmsSize.of(rendered);
		if (size.segments() > SmsSize.MAX_SEGMENTS) {
			throw new ApiException(ErrorCode.MESSAGE_TOO_LONG);
		}
		return new RenderedContent(rendered, size.encoding(), size.length(), size.segments());
	}

	private Template find(long id) {
		return templates.findByIdAndOrganizationId(id, organizationId())
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	/** 立即寫入，讓名稱重複與版本衝突在這裡轉成對應的錯誤代碼。 */
	private TemplateResponse save(Template template) {
		try {
			return TemplateResponse.from(templates.saveAndFlush(template));
		}
		catch (OptimisticLockingFailureException ex) {
			throw new ApiException(ErrorCode.VERSION_CONFLICT);
		}
		catch (DataIntegrityViolationException ex) {
			String message = ex.getMostSpecificCause().getMessage();
			if (message != null && message.contains("uq_templates_name")) {
				throw new ApiException(ErrorCode.DUPLICATE_NAME);
			}
			throw ex;
		}
	}

	private long organizationId() {
		return currentUserProvider.currentUser().organizationId();
	}

	private static void requireValidContent(String content) {
		if (!new TemplateContent(content).isValid()) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, List.of(new ApiFieldError("content",
					"變數格式須為 {{name}}，名稱限英文字母、數字、底線，且以字母開頭")));
		}
	}

	/** SQL Server 的 LIKE 除了 % 與 _，[ 也是萬用字元。 */
	private static String escapeLike(String value) {
		return value.replaceAll("[!%_\\[]", "!$0");
	}

}
