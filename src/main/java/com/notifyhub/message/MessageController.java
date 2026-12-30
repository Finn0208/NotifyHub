package com.notifyhub.message;

import java.time.Instant;

import com.notifyhub.common.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/messages")
class MessageController {

	private final MessageService service;

	MessageController(MessageService service) {
		this.service = service;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.ACCEPTED)
	MessageResponse send(@RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String idempotencyKey,
			@Valid @RequestBody SendMessageRequest request) {
		return service.send(idempotencyKey, request);
	}

	// page 設上限，避免 page × size 超過 JPA 可用的 int 範圍
	@GetMapping
	PageResponse<MessageResponse> list(@RequestParam(required = false) MessageStatus status,
			@RequestParam(required = false) String phone, @RequestParam(required = false) Long batchId,
			@RequestParam(required = false) Instant from,
			@RequestParam(required = false) Instant to,
			@RequestParam(defaultValue = "0") @Min(0) @Max(1_000_000) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		return service.list(status, phone, batchId, from, to, page, size);
	}

	@GetMapping("/{id}")
	MessageDetailResponse get(@PathVariable long id) {
		return service.get(id);
	}

	@PostMapping("/{id}/cancel")
	MessageDetailResponse cancel(@PathVariable long id) {
		return service.cancel(id);
	}

	@PostMapping("/{id}/retry")
	MessageDetailResponse retry(@PathVariable long id) {
		return service.retry(id);
	}

}
