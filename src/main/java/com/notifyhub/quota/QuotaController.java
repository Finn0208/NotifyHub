package com.notifyhub.quota;

import java.time.Instant;

import com.notifyhub.common.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/quota")
class QuotaController {

	private final QuotaService service;

	QuotaController(QuotaService service) {
		this.service = service;
	}

	@GetMapping
	QuotaResponse get() {
		return service.get();
	}

	@PostMapping("/top-ups")
	@ResponseStatus(HttpStatus.CREATED)
	QuotaTransactionResponse topUp(@RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String idempotencyKey,
			@Valid @RequestBody TopUpRequest request) {
		return service.topUp(idempotencyKey, request);
	}

	// page 設上限，避免 page × size 超過 JPA 可用的 int 範圍
	@GetMapping("/transactions")
	PageResponse<QuotaTransactionResponse> transactions(@RequestParam(required = false) QuotaTransactionType type,
			@RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
			@RequestParam(defaultValue = "0") @Min(0) @Max(1_000_000) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		return service.transactions(type, from, to, page, size);
	}

}
