package com.notifyhub.member;

import static com.notifyhub.member.MemberAccounts.PASSWORD;
import static com.notifyhub.member.MemberAccounts.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import com.notifyhub.MessagingFixture;
import com.notifyhub.TestDatabaseConfiguration;
import com.notifyhub.common.Role;
import com.notifyhub.member.MemberAccounts.Account;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.json.JsonMapper;

/**
 * 以真正的 token 確認每個端點的權限。被拒絕的請求都是「換成有權限的角色就會成功」的請求，且不可改動任何資料。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EndpointPermissionTests {

	private static final Set<Role> EVERYONE = EnumSet.allOf(Role.class);

	private static final Set<Role> EDITORS = EnumSet.of(Role.ADMIN, Role.OPERATOR);

	private static final Set<Role> ADMIN_ONLY = EnumSet.of(Role.ADMIN);

	private static final String REPORT_PERIOD = "?from=2026-12-01&to=2026-12-02";

	/** 不需登入的端點，由 RegistrationTests 與 LoginTests 測試。 */
	private static final Set<String> PUBLIC_ENDPOINTS = Set.of("POST /api/v1/auth/register", "POST /api/v1/auth/login");

	/** 新增端點時必須加入這裡，否則 {@link #everyEndpointIsListed} 會失敗。 */
	private static final List<Endpoint> ENDPOINTS = List.of(
			new Endpoint("GET /api/v1/templates", EVERYONE, data -> get("/api/v1/templates")),
			new Endpoint("POST /api/v1/templates", EDITORS,
					data -> json(post("/api/v1/templates"),
							"{\"name\": \"" + UUID.randomUUID() + "\", \"content\": \"內容\"}")),
			new Endpoint("GET /api/v1/templates/{id}", EVERYONE,
					data -> get("/api/v1/templates/{id}", data.draftTemplate())),
			new Endpoint("PUT /api/v1/templates/{id}", EDITORS,
					data -> json(put("/api/v1/templates/{id}", data.draftTemplate()),
							"{\"name\": \"" + UUID.randomUUID() + "\", \"content\": \"新內容\", \"version\": 0}")),
			new Endpoint("POST /api/v1/templates/{id}/activate", EDITORS,
					data -> post("/api/v1/templates/{id}/activate", data.draftTemplate())),
			new Endpoint("POST /api/v1/templates/{id}/archive", EDITORS,
					data -> post("/api/v1/templates/{id}/archive", data.draftTemplate())),
			new Endpoint("POST /api/v1/templates/{id}/preview", EVERYONE,
					data -> json(post("/api/v1/templates/{id}/preview", data.draftTemplate()), "{\"variables\": {}}")),
			new Endpoint("POST /api/v1/messages", EDITORS, data -> messageRequest(data.activeTemplate())),
			new Endpoint("GET /api/v1/messages", EVERYONE, data -> get("/api/v1/messages")),
			new Endpoint("GET /api/v1/messages/{id}", EVERYONE,
					data -> get("/api/v1/messages/{id}", data.pendingMessage())),
			new Endpoint("POST /api/v1/messages/{id}/cancel", EDITORS,
					data -> post("/api/v1/messages/{id}/cancel", data.pendingMessage())),
			new Endpoint("POST /api/v1/messages/{id}/retry", EDITORS,
					data -> post("/api/v1/messages/{id}/retry", data.failedMessage())),
			new Endpoint("POST /api/v1/batches", EDITORS, data -> batchRequest(data.activeTemplate())),
			new Endpoint("GET /api/v1/batches", EVERYONE, data -> get("/api/v1/batches")),
			new Endpoint("GET /api/v1/batches/{id}", EVERYONE, data -> get("/api/v1/batches/{id}", data.batch())),
			new Endpoint("POST /api/v1/batches/{id}/cancel", EDITORS,
					data -> post("/api/v1/batches/{id}/cancel", data.batch())),
			new Endpoint("GET /api/v1/quota", EVERYONE, data -> get("/api/v1/quota")),
			new Endpoint("POST /api/v1/quota/top-ups", ADMIN_ONLY, data -> topUpRequest(100)),
			new Endpoint("GET /api/v1/quota/transactions", EVERYONE, data -> get("/api/v1/quota/transactions")),
			new Endpoint("GET /api/v1/reports/daily", EVERYONE, data -> get("/api/v1/reports/daily" + REPORT_PERIOD)),
			new Endpoint("GET /api/v1/reports/daily.csv", EVERYONE,
					data -> get("/api/v1/reports/daily.csv" + REPORT_PERIOD)),
			new Endpoint("GET /api/v1/reports/templates", EVERYONE,
					data -> get("/api/v1/reports/templates" + REPORT_PERIOD)),
			new Endpoint("GET /api/v1/me", EVERYONE, data -> get("/api/v1/me")),
			new Endpoint("PUT /api/v1/me/password", EVERYONE,
					data -> json(put("/api/v1/me/password"),
							"{\"currentPassword\": \"" + PASSWORD + "\", \"newPassword\": \"another long password\"}")),
			new Endpoint("GET /api/v1/members", ADMIN_ONLY, data -> get("/api/v1/members")),
			new Endpoint("POST /api/v1/members", ADMIN_ONLY,
					data -> json(post("/api/v1/members"), "{\"email\": \"" + UUID.randomUUID()
							+ "@example.com\", \"name\": \"新會員\", \"role\": \"VIEWER\", \"password\": \"" + PASSWORD + "\"}")),
			new Endpoint("GET /api/v1/members/{id}", ADMIN_ONLY,
					data -> get("/api/v1/members/{id}", data.activeMember())),
			new Endpoint("PUT /api/v1/members/{id}", ADMIN_ONLY,
					data -> json(put("/api/v1/members/{id}", data.activeMember()),
							"{\"name\": \"改名\", \"role\": \"OPERATOR\"}")),
			new Endpoint("POST /api/v1/members/{id}/disable", ADMIN_ONLY,
					data -> post("/api/v1/members/{id}/disable", data.activeMember())),
			new Endpoint("POST /api/v1/members/{id}/enable", ADMIN_ONLY,
					data -> post("/api/v1/members/{id}/enable", data.disabledMember())),
			new Endpoint("PUT /api/v1/members/{id}/password", ADMIN_ONLY,
					data -> json(put("/api/v1/members/{id}/password", data.activeMember()),
							"{\"newPassword\": \"another long password\"}")));

	private record Endpoint(String name, Set<Role> allowed, Function<Data, MockHttpServletRequestBuilder> request) {

		@Override
		public String toString() {
			return name;
		}

	}

	/** 每個案例各自建立，讓有權限的請求都能成功。 */
	private record Data(long draftTemplate, long activeTemplate, long pendingMessage, long failedMessage, long batch,
			long activeMember, long disabledMember) {
	}

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JsonMapper json;

	@Autowired
	private RequestMappingHandlerMapping requestMappingHandlerMapping;

	private MessagingFixture fixture;

	private MemberAccounts accounts;

	private Account admin;

	private String passwordHash;

	private long organizationId;

	private final Map<Role, String> tokens = new EnumMap<>(Role.class);

	@BeforeAll
	void loginAsEveryRole() throws Exception {
		fixture = new MessagingFixture(jdbc);
		accounts = new MemberAccounts(mvc, jdbc, json);
		admin = accounts.register();
		passwordHash = jdbc.queryForObject("SELECT password_hash FROM members WHERE id = ?", String.class, admin.id());
		organizationId = admin.organizationId();
		for (Role role : Role.values()) {
			tokens.put(role, accounts.token(accounts.addMember(admin, role)));
		}
		mvc.perform(topUpRequest(100_000).with(bearer(tokens.get(Role.ADMIN)))).andExpect(status().isCreated());
	}

	@AfterEach
	void restoreSharedState() {
		fixture.excludeExistingMessagesFromDispatch();
		// 修改密碼會使 token 失效，還原後其他案例才能繼續使用
		jdbc.update("UPDATE members SET password_hash = ?, token_version = 0 WHERE organization_id = ?", passwordHash,
				organizationId);
	}

	@Test
	void everyEndpointIsListed() {
		Set<String> actual = requestMappingHandlerMapping.getHandlerMethods()
			.entrySet()
			.stream()
			.filter(entry -> entry.getValue().getBeanType().getPackageName().startsWith("com.notifyhub"))
			.flatMap(entry -> entry.getKey()
				.getMethodsCondition()
				.getMethods()
				.stream()
				.flatMap(method -> entry.getKey().getPatternValues().stream().map(path -> method + " " + path)))
			.collect(Collectors.toCollection(TreeSet::new));

		Set<String> listed = ENDPOINTS.stream().map(Endpoint::name).collect(Collectors.toCollection(TreeSet::new));
		listed.addAll(PUBLIC_ENDPOINTS);
		assertThat(actual).isEqualTo(listed);
	}

	static Stream<Arguments> allowed() {
		return ENDPOINTS.stream().flatMap(endpoint -> endpoint.allowed().stream().map(role -> Arguments.of(role, endpoint)));
	}

	static Stream<Arguments> denied() {
		return ENDPOINTS.stream()
			.flatMap(endpoint -> EnumSet.complementOf(EnumSet.copyOf(endpoint.allowed()))
				.stream()
				.map(role -> Arguments.of(role, endpoint)));
	}

	static Stream<Endpoint> endpoints() {
		return ENDPOINTS.stream();
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource
	void allowed(Role role, Endpoint endpoint) throws Exception {
		mvc.perform(endpoint.request().apply(createData()).with(bearer(tokens.get(role))))
			.andExpect(status().is2xxSuccessful());
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource
	void denied(Role role, Endpoint endpoint) throws Exception {
		Data data = createData();
		Map<String, Object> before = databaseState();
		mvc.perform(endpoint.request().apply(data).with(bearer(tokens.get(role))))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		assertThat(databaseState()).isEqualTo(before);
	}

	@ParameterizedTest
	@MethodSource("endpoints")
	void unauthenticated(Endpoint endpoint) throws Exception {
		Data data = createData();
		Map<String, Object> before = databaseState();
		mvc.perform(endpoint.request().apply(data))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
		assertThat(databaseState()).isEqualTo(before);
	}

	private Data createData() throws Exception {
		long draft = fixture.createTemplate(organizationId, "內容", "DRAFT");
		long active = fixture.createTemplate(organizationId, "內容", "ACTIVE");
		long pending = createAsAdmin(messageRequest(active));
		long failed = createAsAdmin(messageRequest(active));
		jdbc.update("UPDATE messages SET status = 'FAILED', next_attempt_at = NULL WHERE id = ?", failed);
		long disabled = accounts.addMember(admin, Role.VIEWER).id();
		jdbc.update("UPDATE members SET status = 'DISABLED' WHERE id = ?", disabled);
		return new Data(draft, active, pending, failed, createAsAdmin(batchRequest(active)),
				accounts.addMember(admin, Role.VIEWER).id(), disabled);
	}

	private long createAsAdmin(MockHttpServletRequestBuilder request) throws Exception {
		String body = mvc.perform(request.with(bearer(tokens.get(Role.ADMIN))))
			.andExpect(status().isAccepted())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return JsonPath.<Number>read(body, "$.id").longValue();
	}

	/** 企業的所有資料，用來確認請求沒有改動任何內容。 */
	private Map<String, Object> databaseState() {
		Map<String, Object> state = new LinkedHashMap<>();
		for (String table : List.of("members", "templates", "message_batches", "messages", "quota_accounts",
				"quota_transactions")) {
			state.put(table, jdbc.queryForList("SELECT * FROM " + table + " WHERE organization_id = ?", organizationId)
				.stream()
				.map(row -> new ArrayList<>(row.values()))
				.collect(Collectors.toSet()));
		}
		return state;
	}

	private static MockHttpServletRequestBuilder messageRequest(long templateId) {
		return json(post("/api/v1/messages").header("Idempotency-Key", UUID.randomUUID()),
				"{\"templateId\": " + templateId + ", \"phone\": \"0900101001\"}");
	}

	private static MockHttpServletRequestBuilder batchRequest(long templateId) {
		return json(post("/api/v1/batches").header("Idempotency-Key", UUID.randomUUID()), "{\"name\": \"批次\", \"templateId\": "
				+ templateId + ", \"recipients\": [{\"phone\": \"0900101002\"}]}");
	}

	private static MockHttpServletRequestBuilder topUpRequest(int points) {
		return json(post("/api/v1/quota/top-ups").header("Idempotency-Key", UUID.randomUUID()),
				"{\"points\": " + points + "}");
	}

	private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
		return request.contentType(MediaType.APPLICATION_JSON).content(body);
	}

}
