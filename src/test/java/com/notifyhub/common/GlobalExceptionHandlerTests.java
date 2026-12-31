package com.notifyhub.common;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(GlobalExceptionHandlerTests.SampleController.class)
// 只測試例外轉換；認證與授權的錯誤格式由 member 套件的測試涵蓋
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandlerTests.SampleController.class)
class GlobalExceptionHandlerTests {

	@Autowired
	private MockMvc mvc;

	@Test
	void invalidBodyListsFieldErrors() throws Exception {
		mvc.perform(post("/sample").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.status").value(400))
			.andExpect(jsonPath("$.title").value("請求資料有誤"))
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[0].field").value("name"))
			.andExpect(jsonPath("$.errors[0].message").isNotEmpty());
	}

	@Test
	void invalidParameterListsFieldErrors() throws Exception {
		mvc.perform(get("/sample/page").param("size", "101"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[0].field").value("size"));
	}

	@Test
	void malformedJsonAndMissingHeaderAreValidationErrors() throws Exception {
		mvc.perform(post("/sample").contentType(MediaType.APPLICATION_JSON).content("{"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		mvc.perform(get("/sample/header"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	@Test
	void apiExceptionUsesItsCode() throws Exception {
		mvc.perform(get("/sample/missing"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.title").value("找不到資源"))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	void frameworkErrorsHaveCodes() throws Exception {
		mvc.perform(get("/no-such-path"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		mvc.perform(get("/sample"))
			.andExpect(status().isMethodNotAllowed())
			.andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
	}

	@Test
	void unexpectedErrorDoesNotLeakDetails() throws Exception {
		mvc.perform(get("/sample/crash"))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
			.andExpect(content().string(not(containsString("secret"))));
	}

	record SampleRequest(@NotBlank String name) {
	}

	@RestController
	static class SampleController {

		@PostMapping("/sample")
		void create(@Valid @RequestBody SampleRequest request) {
		}

		@GetMapping("/sample/page")
		void page(@RequestParam @Max(100) int size) {
		}

		@GetMapping("/sample/header")
		void header(@RequestHeader("Idempotency-Key") String key) {
		}

		@GetMapping("/sample/missing")
		void missing() {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}

		@GetMapping("/sample/crash")
		void crash() {
			throw new IllegalStateException("secret");
		}

	}

}
