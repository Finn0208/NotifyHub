package com.notifyhub.member;

import java.net.URI;

import com.notifyhub.common.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/members")
class MemberController {

	private final MemberService service;

	MemberController(MemberService service) {
		this.service = service;
	}

	// page 設上限，避免 page × size 超過 JPA 可用的 int 範圍
	@GetMapping
	PageResponse<MemberResponse> list(@RequestParam(required = false) MemberStatus status,
			@RequestParam(defaultValue = "0") @Min(0) @Max(1_000_000) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		return service.list(status, page, size);
	}

	@PostMapping
	ResponseEntity<MemberResponse> create(@Valid @RequestBody CreateMemberRequest request) {
		MemberResponse created = service.create(request);
		return ResponseEntity.created(URI.create("/api/v1/members/" + created.id())).body(created);
	}

	@GetMapping("/{id}")
	MemberResponse get(@PathVariable long id) {
		return service.get(id);
	}

	@PutMapping("/{id}")
	MemberResponse update(@PathVariable long id, @Valid @RequestBody UpdateMemberRequest request) {
		return service.update(id, request);
	}

	@PostMapping("/{id}/disable")
	MemberResponse disable(@PathVariable long id) {
		return service.disable(id);
	}

	@PostMapping("/{id}/enable")
	MemberResponse enable(@PathVariable long id) {
		return service.enable(id);
	}

	@PutMapping("/{id}/password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void resetPassword(@PathVariable long id, @Valid @RequestBody ResetPasswordRequest request) {
		service.resetPassword(id, request);
	}

}
