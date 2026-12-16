package com.contentops.metrics;

import com.contentops.auth.domain.MemberRole;
import com.contentops.auth.service.AuthService;
import com.contentops.auth.service.MemberService;
import com.contentops.metrics.service.CostMetricsService;
import com.contentops.support.TestMembers;
import com.contentops.support.TestMembers.LoggedIn;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 비용 집계 API. 같은 DB 에 다른 데이터가 있을 수 있어 "넣기 전 → 넣은 후"의 차이로 검증한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("비용 집계 API")
class CostMetricsIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberService memberService;
    @Autowired AuthService authService;

    TestMembers members;
    LoggedIn admin;
    LoggedIn creator;

    @BeforeEach
    void setUp() {
        members = new TestMembers(memberService, authService, jdbc);
        admin = members.login(MemberRole.ADMIN);
        creator = members.login(MemberRole.CREATOR);
    }

    @AfterEach
    void cleanUp() {
        members.cleanUp();
    }

    @Test
    @DisplayName("오늘 날짜 합계: 성공 2·실패 1 을 넣으면 job·토큰·비용이 그만큼 늘어난다")
    void 오늘_합계() throws Exception {
        JsonNode before = today();

        long contentId = jdbc.queryForObject(
                "insert into content (title, creator_id) values ('m', ?) returning id", Long.class, creator.id());
        insertJob(contentId, "m1", "SUCCEEDED", 100, 50, "0.001000", 100);
        insertJob(contentId, "m2", "SUCCEEDED", 100, 50, "0.001000", 300);
        insertJob(contentId, "m3", "FAILED", null, null, null, null);

        JsonNode after = today();
        assertThat(after.get("jobs").asLong() - count(before, "jobs")).isEqualTo(3);
        assertThat(after.get("succeeded").asLong() - count(before, "succeeded")).isEqualTo(2);
        assertThat(after.get("failed").asLong() - count(before, "failed")).isEqualTo(1);
        assertThat(after.get("promptTokens").asLong() - count(before, "promptTokens")).isEqualTo(200);
        assertThat(after.get("completionTokens").asLong() - count(before, "completionTokens")).isEqualTo(100);
        assertThat(after.get("costUsd").decimalValue().subtract(cost(before))).isEqualByComparingTo("0.002");
        assertThat(after.get("avgLatencyMs").isNumber()).isTrue();
        assertThat(after.get("failureRate").asDouble()).isBetween(0.0, 1.0);
    }

    @Test
    @DisplayName("ADMIN 이 아니면 403, from > to 는 400, 파라미터 누락도 400")
    void 권한과_입력_검증() throws Exception {
        String today = LocalDate.now(CostMetricsService.REPORT_ZONE).toString();
        String yesterday = LocalDate.now(CostMetricsService.REPORT_ZONE).minusDays(1).toString();

        mvc.perform(get("/api/admin/metrics/costs").header("Authorization", creator.bearer())
                        .param("from", today).param("to", today))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/metrics/costs").header("Authorization", admin.bearer())
                        .param("from", today).param("to", yesterday))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(get("/api/admin/metrics/costs").header("Authorization", admin.bearer()).param("from", today))
                .andExpect(status().isBadRequest());
    }

    // --- helpers ---

    /** 오늘(Asia/Seoul) 하루 집계. 데이터가 없으면 null. */
    private JsonNode today() throws Exception {
        String date = LocalDate.now(CostMetricsService.REPORT_ZONE).toString();
        String body = mvc.perform(get("/api/admin/metrics/costs").header("Authorization", admin.bearer())
                        .param("from", date).param("to", date))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode arr = objectMapper.readTree(body);
        assertThat(arr.size()).isLessThanOrEqualTo(1);
        return arr.isEmpty() ? null : arr.get(0);
    }

    private static long count(JsonNode node, String field) {
        return node == null ? 0 : node.get(field).asLong();
    }

    private static BigDecimal cost(JsonNode node) {
        return node == null ? BigDecimal.ZERO : node.get("costUsd").decimalValue();
    }

    private void insertJob(long contentId, String key, String status, Integer pt, Integer ct, String cost,
                           Integer latency) {
        jdbc.update("insert into generation_job (content_id, idempotency_key, status, attempts, prompt_tokens, "
                        + "completion_tokens, cost_usd, latency_ms) values (?, ?, ?, 1, ?, ?, ?::numeric, ?)",
                contentId, key, status, pt, ct, cost, latency);
    }
}
