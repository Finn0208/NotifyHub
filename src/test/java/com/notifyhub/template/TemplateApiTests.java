package com.notifyhub.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.jayway.jsonpath.JsonPath;
import com.notifyhub.MessagingFixture;
import com.notifyhub.TestDatabaseConfiguration;
import com.notifyhub.common.ApiException;
import com.notifyhub.common.CurrentUser;
import com.notifyhub.common.CurrentUserProvider;
import com.notifyhub.common.ErrorCode;
import com.notifyhub.common.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * 每個測試建立自己的企業，因此不需要清除資料。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@WithMockUser(roles = "OPERATOR")
class TemplateApiTests {

	private static final String TEMPLATES = "/api/v1/templates";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JsonMapper json;

	@Autowired
	private TemplateService service;

	@Autowired
	private TemplateRepository repository;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@MockitoBean
	private CurrentUserProvider currentUserProvider;

	private long organizationId;

	@BeforeEach
	void useNewOrganization() {
		organizationId = createOrganization();
		loginAs(organizationId);
	}

	@Test
	void createsDraftAndReadsItBack() throws Exception {
		String body = create(" 驗證碼 ", "{{name}} 您好，驗證碼 {{code}}").andExpect(status().isCreated())
			.andExpect(jsonPath("$.name").value("驗證碼"))
			.andExpect(jsonPath("$.status").value("DRAFT"))
			.andExpect(jsonPath("$.version").value(0))
			.andExpect(jsonPath("$.variables", contains("name", "code")))
			.andReturn()
			.getResponse()
			.getContentAsString();
		long id = JsonPath.<Number>read(body, "$.id").longValue();
		// 讀回的時間精度須與建立時相同
		String createdAt = JsonPath.read(body, "$.createdAt");
		mvc.perform(get(TEMPLATES + "/" + id))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.content").value("{{name}} 您好，驗證碼 {{code}}"))
			.andExpect(jsonPath("$.createdAt").value(createdAt));
		assertThat(jdbc.queryForObject("SELECT created_by FROM templates WHERE id = ?", Long.class, id))
			.isEqualTo(memberId(organizationId));
	}

	@Test
	void createReturnsLocation() throws Exception {
		create("位置", "內容").andExpect(header().exists("Location"));
	}

	@Test
	void rejectsInvalidFields() throws Exception {
		create("　", "內容").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("name"));
		create("a".repeat(101), "內容").andExpect(status().isBadRequest());
		create("名稱", "a".repeat(1001)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("content"));
		create("名稱", "{{ name }}").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[0].field").value("content"));
		long id = createId("名稱");
		send(put(TEMPLATES + "/" + id), Map.of("name", "名稱", "content", "內容")).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("version"));
	}

	@Test
	void updatesDraftAndActiveTemplates() throws Exception {
		long id = createId("原名");
		update(id, "新名", "新內容", 0).andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("新名"))
			.andExpect(jsonPath("$.version").value(1));
		action(id, "activate").andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("ACTIVE"))
			.andExpect(jsonPath("$.version").value(2));
		update(id, "新名", "再改", 2).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
	}

	@Test
	void activeTemplateCanOnlyBeArchived() throws Exception {
		long id = createId("流程");
		action(id, "activate").andExpect(status().isOk());
		expectError(action(id, "activate"), 409, "INVALID_STATE");
		action(id, "archive").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ARCHIVED"));
	}

	@Test
	void draftCanBeArchivedAndArchivedIsFinal() throws Exception {
		long id = createId("草稿");
		action(id, "archive").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ARCHIVED"));
		expectError(action(id, "archive"), 409, "INVALID_STATE");
		expectError(action(id, "activate"), 409, "INVALID_STATE");
		expectError(update(id, "改名", "內容", 1), 409, "INVALID_STATE");
	}

	@Test
	void staleVersionIsRejected() throws Exception {
		long id = createId("版本");
		update(id, "版本", "第一次", 0).andExpect(status().isOk());
		expectError(update(id, "版本", "第二次", 0), 409, "VERSION_CONFLICT");
		assertThat(contentOf(id)).isEqualTo("第一次");
	}

	@Test
	void concurrentChangeAfterReadIsRejected() throws Exception {
		long id = createId("競爭");
		assertConflictWhenChangedAfterRead(id,
				() -> service.update(id, new UpdateTemplateRequest("競爭", "落後的修改", 0L)));
		assertConflictWhenChangedAfterRead(id, () -> service.activate(id));
		assertConflictWhenChangedAfterRead(id, () -> service.archive(id));
		assertThat(contentOf(id)).isEqualTo("他人的修改");
	}

	/** 在同一個交易內先讀取模板，再由另一個連線修改，重現讀取與寫入之間的競爭。 */
	private void assertConflictWhenChangedAfterRead(long id, Runnable operation) {
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);
		assertThatExceptionOfType(ApiException.class).isThrownBy(() -> transaction.executeWithoutResult(status -> {
			repository.findByIdAndOrganizationId(id, organizationId).orElseThrow();
			CompletableFuture.runAsync(() -> jdbc
				.update("UPDATE templates SET content = N'他人的修改', version = version + 1 WHERE id = ?", id)).join();
			operation.run();
		})).extracting(ApiException::code).isEqualTo(ErrorCode.VERSION_CONFLICT);
		jdbc.update("UPDATE templates SET version = 0 WHERE id = ?", id);
	}

	@Test
	void duplicateNamesAreRejected() throws Exception {
		long id = createId("Welcome");
		expectError(create("welcome", "內容"), 409, "DUPLICATE_NAME");
		long other = createId("其他");
		expectError(update(other, "WELCOME", "內容", 0), 409, "DUPLICATE_NAME");
		action(id, "archive").andExpect(status().isOk());
		expectError(create("Welcome", "內容"), 409, "DUPLICATE_NAME");

		loginAs(createOrganization());
		create("Welcome", "內容").andExpect(status().isCreated());
	}

	@Test
	void namesDifferingOnlyByEmojiAreDistinct() throws Exception {
		for (String name : List.of("活動", "活動😀", "活動🎉", "活動✅", "活動⭐")) {
			create(name, "內容").andExpect(status().isCreated());
		}
		expectError(create("活動🎉", "內容"), 409, "DUPLICATE_NAME");
	}

	@Test
	void emojiKeywordMatchesOnlyThatEmoji() throws Exception {
		// 各名稱的文字不同，讓此測試不受名稱唯一性影響
		for (String name : List.of("活動🎉", "一般", "笑臉😀", "完成✅", "星號⭐")) {
			create(name, "內容").andExpect(status().isCreated());
		}
		mvc.perform(get(TEMPLATES).param("keyword", "🎉"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].name", contains("活動🎉")));
	}

	@Test
	void previewsRenderedContent() throws Exception {
		long id = createId("預覽", "{{name}} 您好 😀");
		preview(id, Map.of("name", "小明", "unused", "x")).andExpect(status().isOk())
			.andExpect(jsonPath("$.content").value("小明 您好 😀"))
			.andExpect(jsonPath("$.encoding").value("UCS2"))
			.andExpect(jsonPath("$.length").value(8))
			.andExpect(jsonPath("$.segments").value(1));
		expectError(preview(id, Map.of("name", " ")), 400, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[0].field").value("variables.name"));
		send(post(TEMPLATES + "/" + id + "/preview"), Map.of()).andExpect(status().isBadRequest());
	}

	@Test
	void previewRejectsMoreThanFiveSegments() throws Exception {
		long id = createId("長度", "{{text}}");
		preview(id, Map.of("text", "a".repeat(765))).andExpect(status().isOk())
			.andExpect(jsonPath("$.encoding").value("GSM7"))
			.andExpect(jsonPath("$.segments").value(5));
		expectError(preview(id, Map.of("text", "a".repeat(766))), 422, "MESSAGE_TOO_LONG");
	}

	@Test
	void listFiltersSortsAndPages() throws Exception {
		createId("甲通知");
		long active = createId("乙通知");
		createId("丙");
		action(active, "activate").andExpect(status().isOk());

		mvc.perform(get(TEMPLATES))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].name", contains("丙", "乙通知", "甲通知")))
			.andExpect(jsonPath("$.page").value(0))
			.andExpect(jsonPath("$.size").value(20))
			.andExpect(jsonPath("$.totalItems").value(3));
		mvc.perform(get(TEMPLATES).param("page", "1").param("size", "2"))
			.andExpect(jsonPath("$.items[*].name", contains("甲通知")))
			.andExpect(jsonPath("$.totalItems").value(3));
		mvc.perform(get(TEMPLATES).param("status", "ACTIVE")).andExpect(jsonPath("$.items[*].name", contains("乙通知")));
		mvc.perform(get(TEMPLATES).param("keyword", "通知").param("status", "DRAFT"))
			.andExpect(jsonPath("$.items[*].name", contains("甲通知")));
		mvc.perform(get(TEMPLATES).param("status", "UNKNOWN")).andExpect(status().isBadRequest());
		mvc.perform(get(TEMPLATES).param("size", "101")).andExpect(status().isBadRequest());
	}

	@ParameterizedTest
	@ValueSource(strings = { "%", "_", "[", "!" })
	void keywordWildcardsAreLiteral(String character) throws Exception {
		createId("一般");
		createId("含" + character + "字元");
		mvc.perform(get(TEMPLATES).param("keyword", character))
			.andExpect(jsonPath("$.items[*].name", contains("含" + character + "字元")));
	}

	@Test
	void otherOrganizationsTemplatesAreNotAccessible() throws Exception {
		long id = createId("機密");
		loginAs(createOrganization());

		expectError(mvc.perform(get(TEMPLATES + "/" + id)), 404, "NOT_FOUND");
		expectError(update(id, "竄改", "竄改", 0), 404, "NOT_FOUND");
		expectError(action(id, "activate"), 404, "NOT_FOUND");
		expectError(action(id, "archive"), 404, "NOT_FOUND");
		expectError(preview(id, Map.of()), 404, "NOT_FOUND");
		mvc.perform(get(TEMPLATES))
			.andExpect(jsonPath("$.items", empty()))
			.andExpect(jsonPath("$.totalItems").value(0));

		assertThat(jdbc.queryForMap("SELECT name, status, version FROM templates WHERE id = ?", id))
			.containsEntry("name", "機密")
			.containsEntry("status", "DRAFT")
			.containsEntry("version", 0L);
	}

	private long createOrganization() {
		long id = jdbc.queryForObject("INSERT INTO organizations (name) OUTPUT inserted.id VALUES (N'測試企業')", Long.class);
		new MessagingFixture(jdbc).createMember(id);
		return id;
	}

	private long memberId(long organizationId) {
		return new MessagingFixture(jdbc).memberId(organizationId);
	}

	private void loginAs(long organizationId) {
		given(currentUserProvider.currentUser()).willReturn(
				new CurrentUser(memberId(organizationId), organizationId, Role.OPERATOR));
	}

	private String contentOf(long id) {
		return jdbc.queryForObject("SELECT content FROM templates WHERE id = ?", String.class, id);
	}

	private long createId(String name) throws Exception {
		return createId(name, "內容");
	}

	private long createId(String name, String content) throws Exception {
		String body = create(name, content).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		return JsonPath.<Number>read(body, "$.id").longValue();
	}

	private ResultActions create(String name, String content) throws Exception {
		return send(post(TEMPLATES), Map.of("name", name, "content", content));
	}

	private ResultActions update(long id, String name, String content, long version) throws Exception {
		return send(put(TEMPLATES + "/" + id), Map.of("name", name, "content", content, "version", version));
	}

	private ResultActions action(long id, String action) throws Exception {
		return mvc.perform(post(TEMPLATES + "/" + id + "/" + action));
	}

	private ResultActions preview(long id, Map<String, String> variables) throws Exception {
		return send(post(TEMPLATES + "/" + id + "/preview"), Map.of("variables", variables));
	}

	private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
		return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
	}

	private static ResultActions expectError(ResultActions result, int status, String code) throws Exception {
		return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
	}

}
