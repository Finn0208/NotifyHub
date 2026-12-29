package com.notifyhub.template;

import java.net.URI;

import com.notifyhub.common.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/templates")
class TemplateController {

	private final TemplateService service;

	TemplateController(TemplateService service) {
		this.service = service;
	}

	// page 設上限，避免 page × size 超過 JPA 可用的 int 範圍
	@GetMapping
	PageResponse<TemplateResponse> list(@RequestParam(required = false) TemplateStatus status,
			@RequestParam(required = false) @Size(max = 100) String keyword,
			@RequestParam(defaultValue = "0") @Min(0) @Max(1_000_000) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		return service.list(status, keyword, page, size);
	}

	@PostMapping
	ResponseEntity<TemplateResponse> create(@Valid @RequestBody CreateTemplateRequest request) {
		TemplateResponse created = service.create(request);
		return ResponseEntity.created(URI.create("/api/v1/templates/" + created.id())).body(created);
	}

	@GetMapping("/{id}")
	TemplateResponse get(@PathVariable long id) {
		return service.get(id);
	}

	@PutMapping("/{id}")
	TemplateResponse update(@PathVariable long id, @Valid @RequestBody UpdateTemplateRequest request) {
		return service.update(id, request);
	}

	@PostMapping("/{id}/activate")
	TemplateResponse activate(@PathVariable long id) {
		return service.activate(id);
	}

	@PostMapping("/{id}/archive")
	TemplateResponse archive(@PathVariable long id) {
		return service.archive(id);
	}

	@PostMapping("/{id}/preview")
	PreviewResponse preview(@PathVariable long id, @RequestBody PreviewRequest request) {
		return service.preview(id, request);
	}

}
