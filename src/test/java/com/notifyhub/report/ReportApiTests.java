package com.notifyhub.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.notifyhub.MessagingFixture;
import com.notifyhub.TestDatabaseConfiguration;
import com.notifyhub.common.CurrentUser;
import com.notifyhub.common.CurrentUserProvider;
import com.notifyhub.common.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 訊息直接以 SQL 建立，才能指定狀態與建立時間。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@WithMockUser(roles = "ADMIN")
class ReportApiTests {

	private static final String DAILY = "/api/v1/reports/daily";

	private static final String CSV = "/api/v1/reports/daily.csv";

	private static final String TEMPLATES = "/api/v1/reports/templates";

	private static final List<String> COLUMNS = List.of("date", "created", "accepted", "delivered", "undelivered",
			"failed", "cancelled", "deliveryRate", "points");

	/** 台北時間 2026-03-10 中午。 */
	private static final String NOON = "2026-03-10T04:00:00Z";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JsonMapper json;

	@MockitoBean
	private CurrentUserProvider currentUserProvider;

	private MessagingFixture fixture;

	private long organizationId;

	private long templateId;

	@BeforeEach
	void useNewOrganization() {
		fixture = new MessagingFixture(jdbc);
		organizationId = fixture.createOrganization(1000);
		templateId = fixture.createTemplate(organizationId, "測試內容", "ACTIVE");
		given(currentUserProvider.currentUser())
			.willReturn(new CurrentUser(fixture.memberId(organizationId), organizationId, Role.ADMIN));
	}

	@Test
	void messagesAroundTaipeiMidnightBelongToDifferentDays() throws Exception {
		insert("SENT", 1, "2026-03-10T15:59:59.999999Z");
		insert("SENT", 2, "2026-03-10T16:00:00Z");

		report(DAILY, "2026-03-10", "2026-03-11").andExpect(jsonPath("$.from").value("2026-03-10"))
			.andExpect(jsonPath("$.to").value("2026-03-11"))
			.andExpect(jsonPath("$.items[*].date", contains("2026-03-10", "2026-03-11")))
			.andExpect(jsonPath("$.items[*].points", contains(1, 2)));
	}

	@Test
	void bothEndsAreIncludedAndNothingBeyondThem() throws Exception {
		insert("SENT", 1, "2026-03-09T15:59:59.999999Z"); // 台北 3/9 最後一刻
		insert("SENT", 2, "2026-03-09T16:00:00Z"); // 台北 3/10 開始
		insert("SENT", 3, "2026-03-11T15:59:59.999999Z"); // 台北 3/11 最後一刻
		insert("SENT", 4, "2026-03-11T16:00:00Z"); // 台北 3/12 開始

		report(DAILY, "2026-03-10", "2026-03-11").andExpect(jsonPath("$.items[*].points", contains(2, 3)));
		report(TEMPLATES, "2026-03-10", "2026-03-11").andExpect(jsonPath("$.items[*].created", contains(2)))
			.andExpect(jsonPath("$.items[*].points", contains(5)));
		report(DAILY, "2026-03-10", "2026-03-10").andExpect(jsonPath("$.items[*].points", contains(2)));
	}

	@Test
	void countsEveryStatusAndChargesOnlyAcceptedMessages() throws Exception {
		for (String status : List.of("PENDING", "PROCESSING", "RETRY_WAIT", "SENT", "DELIVERED", "DELIVERED",
				"UNDELIVERED", "FAILED", "CANCELLED")) {
			insert(status, 2, NOON);
		}

		for (String path : List.of(DAILY, TEMPLATES)) {
			report(path, "2026-03-10", "2026-03-10").andExpect(jsonPath("$.items", hasSize(1)))
				.andExpect(jsonPath("$.items[0].created").value(9))
				.andExpect(jsonPath("$.items[0].accepted").value(4))
				.andExpect(jsonPath("$.items[0].delivered").value(2))
				.andExpect(jsonPath("$.items[0].undelivered").value(1))
				.andExpect(jsonPath("$.items[0].failed").value(1))
				.andExpect(jsonPath("$.items[0].cancelled").value(1))
				.andExpect(jsonPath("$.items[0].deliveryRate").value(0.5))
				.andExpect(jsonPath("$.items[0].points").value(8));
		}
	}

	@Test
	void deliveryRateIsNullOnlyWithoutAcceptedMessages() throws Exception {
		insert("FAILED", 1, "2026-03-10T04:00:00Z");
		insert("SENT", 1, "2026-03-11T04:00:00Z");
		insert("DELIVERED", 1, "2026-03-12T04:00:00Z");
		insert("DELIVERED", 1, "2026-03-12T04:00:00Z");
		insert("UNDELIVERED", 1, "2026-03-12T04:00:00Z");

		JsonNode items = items(DAILY, "2026-03-10", "2026-03-12");
		assertThat(items.get(0).has("deliveryRate")).isTrue();
		assertThat(items.get(0).get("deliveryRate").isNull()).isTrue();
		assertThat(items.get(1).get("deliveryRate").decimalValue()).isEqualByComparingTo("0");
		assertThat(items.get(2).get("deliveryRate").decimalValue()).isEqualByComparingTo("0.6667");
	}

	@Test
	void csvHasSameDaysAndValuesAsJsonIncludingEmptyDays() throws Exception {
		insert("DELIVERED", 3, "2026-03-10T04:00:00Z");
		insert("UNDELIVERED", 1, "2026-03-10T04:00:00Z");
		insert("CANCELLED", 1, "2026-03-12T04:00:00Z");

		List<String> expected = new ArrayList<>();
		expected.add("日期,建立,已接受,已送達,未送達,失敗,取消,送達率,扣點");
		for (JsonNode item : items(DAILY, "2026-03-09", "2026-03-12")) {
			List<String> cells = COLUMNS.stream().map(name -> cell(item.get(name))).toList();
			expected.add(String.join(",", cells));
		}
		assertThat(expected).hasSize(5).contains("2026-03-09,0,0,0,0,0,0,,0", "2026-03-11,0,0,0,0,0,0,,0");

		byte[] csv = report(CSV, "2026-03-09", "2026-03-12")
			.andExpect(content().contentType("text/csv;charset=UTF-8"))
			.andExpect(header().string("Content-Disposition",
					"attachment; filename=\"daily-report_2026-03-09_2026-03-12.csv\""))
			.andReturn()
			.getResponse()
			.getContentAsByteArray();
		assertThat(csv).startsWith(0xEF, 0xBB, 0xBF);
		assertThat(new String(csv, StandardCharsets.UTF_8).substring(1))
			.isEqualTo(String.join("\r\n", expected) + "\r\n");
		assertThat(expected.get(2)).isEqualTo("2026-03-10,2,2,1,1,0,0,0.5000,4");
	}

	@Test
	void templatesAreSortedByCreatedThenIdAndUnusedOnesAreOmitted() throws Exception {
		long archived = fixture.createTemplate(organizationId, "封存", "ARCHIVED");
		long busiest = fixture.createTemplate(organizationId, "最多", "ACTIVE");
		fixture.createTemplate(organizationId, "未使用", "ACTIVE");
		jdbc.update("UPDATE templates SET name = N'一月通知🎉' WHERE id = ?", busiest);
		insert("SENT", 1, NOON);
		insert(organizationId, archived, "SENT", 1, NOON);
		insert(organizationId, busiest, "SENT", 1, NOON);
		insert(organizationId, busiest, "FAILED", 1, NOON);

		report(TEMPLATES, "2026-03-10", "2026-03-10")
			.andExpect(jsonPath("$.items[*].templateId",
					contains((int) busiest, (int) templateId, (int) archived)))
			.andExpect(jsonPath("$.items[0].templateName").value("一月通知🎉"));
	}

	@Test
	void otherOrganizationsAreNeverIncluded() throws Exception {
		insert("SENT", 1, NOON);
		long other = fixture.createOrganization(1000);
		long otherTemplate = fixture.createTemplate(other, "其他企業", "ACTIVE");
		insert(other, otherTemplate, "DELIVERED", 5, NOON);
		insert(other, otherTemplate, "DELIVERED", 5, "2026-03-11T04:00:00Z");

		report(DAILY, "2026-03-10", "2026-03-11").andExpect(jsonPath("$.items[*].created", contains(1, 0)))
			.andExpect(jsonPath("$.items[*].points", contains(1, 0)));
		report(TEMPLATES, "2026-03-10", "2026-03-11")
			.andExpect(jsonPath("$.items[*].templateId", contains((int) templateId)))
			.andExpect(jsonPath("$.items[*].points", contains(1)));
		assertThat(report(CSV, "2026-03-10", "2026-03-11").andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8))
			.endsWith("2026-03-10,1,1,0,0,0,0,0.0000,1\r\n2026-03-11,0,0,0,0,0,0,,0\r\n");
	}

	/** 訊息誤指到其他企業的模板時，也不可洩漏該模板的名稱。 */
	@Test
	void templateOfAnotherOrganizationIsNotExposed() throws Exception {
		long other = fixture.createOrganization(1000);
		insert(organizationId, fixture.createTemplate(other, "其他企業", "ACTIVE"), "SENT", 1, NOON);

		report(TEMPLATES, "2026-03-10", "2026-03-10").andExpect(jsonPath("$.items", hasSize(0)));
	}

	@ParameterizedTest
	@ValueSource(strings = { DAILY, CSV, TEMPLATES })
	void allows92DaysButNot93(String path) throws Exception {
		report(path, "2026-01-01", "2026-04-02");
		assertInvalid(path, "2026-01-01", "2026-04-03");
	}

	@Test
	void returnsEveryDayOfTheLongestPeriod() throws Exception {
		insert("SENT", 1, "2025-12-31T16:00:00Z");
		insert("SENT", 2, "2026-04-02T15:59:59.999999Z");

		report(DAILY, "2026-01-01", "2026-04-02").andExpect(jsonPath("$.items", hasSize(92)))
			.andExpect(jsonPath("$.items[0].points").value(1))
			.andExpect(jsonPath("$.items[91].points").value(2));
	}

	@ParameterizedTest
	@CsvSource({ "2026-03-11, 2026-03-10", "2026-02-30, 2026-03-10", "2026-03-10T00:00:00Z, 2026-03-10",
			"1969-12-31, 1970-01-01", "9998-12-31, 9999-01-01", "abc, 2026-03-10", "'', 2026-03-10" })
	void rejectsInvalidDates(String from, String to) throws Exception {
		assertInvalid(DAILY, from, to);
		assertInvalid(CSV, from, to);
		assertInvalid(TEMPLATES, from, to);
	}

	@ParameterizedTest
	@ValueSource(strings = { DAILY, CSV, TEMPLATES })
	void requiresBothDates(String path) throws Exception {
		mvc.perform(get(path).param("from", "2026-03-10"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		mvc.perform(get(path).param("to", "2026-03-10"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	@Test
	void csvErrorsAreProblemDetailsEvenWhenClientAcceptsOnlyCsv() throws Exception {
		mvc.perform(get(CSV).param("from", "2026-03-11").param("to", "2026-03-10").accept("text/csv"))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[0].field").value("from"));
	}

	private ResultActions report(String path, String from, String to) throws Exception {
		return mvc.perform(get(path).param("from", from).param("to", to)).andExpect(status().isOk());
	}

	private void assertInvalid(String path, String from, String to) throws Exception {
		mvc.perform(get(path).param("from", from).param("to", to))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	private JsonNode items(String path, String from, String to) throws Exception {
		return json.readTree(report(path, from, to).andReturn().getResponse().getContentAsByteArray()).get("items");
	}

	/** JSON 的數字會省略結尾的 0，送達率補回 4 位小數再比對。 */
	private static String cell(JsonNode value) {
		if (value.isNull()) {
			return "";
		}
		return value.isFloatingPointNumber() ? value.decimalValue().setScale(4).toPlainString() : value.asString();
	}

	private void insert(String status, int segments, String createdAt) {
		insert(organizationId, templateId, status, segments, createdAt);
	}

	private void insert(long organizationId, long templateId, String status, int segments, String createdAt) {
		jdbc.update("""
				INSERT INTO messages (organization_id, template_id, phone, content, encoding, segments, status,
				                      idempotency_key, request_hash, created_by, created_at)
				VALUES (?, ?, '+886900000000', N'測試內容', 'UCS2', ?, ?, ?, 'hash', ?, ?)""", organizationId,
				templateId, segments, status, UUID.randomUUID().toString(), fixture.memberId(organizationId),
				Instant.parse(createdAt).atOffset(ZoneOffset.UTC));
	}

}
