package com.contentops.review;

import com.contentops.auth.domain.MemberRole;
import com.contentops.auth.service.AuthService;
import com.contentops.auth.service.MemberService;
import com.contentops.common.audit.AuditLog;
import com.contentops.common.audit.AuditLogReader;
import com.contentops.common.audit.AuditLogger;
import com.contentops.job.worker.JobProcessor;
import com.contentops.support.TestMembers;
import com.contentops.support.TestMembers.LoggedIn;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 사람 검수(승인·반려)·발행·감사 로그. docker compose up -d postgres redis 상태에서 돈다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("검수·발행·감사 로그")
class ReviewPublishIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberService memberService;
    @Autowired AuthService authService;
    @Autowired JobProcessor processor;
    @Autowired AuditLogReader auditLogReader;

    TestMembers members;
    LoggedIn creator;
    LoggedIn reviewer;
    LoggedIn admin;

    @BeforeEach
    void setUp() {
        members = new TestMembers(memberService, authService, jdbc);
        creator = members.login(MemberRole.CREATOR);
        reviewer = members.login(MemberRole.REVIEWER);
        admin = members.login(MemberRole.ADMIN);
    }

    @AfterEach
    void cleanUp() {
        members.cleanUp();
    }

    @Test
    @DisplayName("전체 흐름: 생성 요청 → 워커 → 승인 → 발행, 감사 로그에 전이 4건")
    void 승인_발행_흐름() throws Exception {
        long id = createContent();
        mvc.perform(post("/api/contents/{id}/generate", id)
                        .header("Authorization", creator.bearer()).header("Idempotency-Key", "flow"))
                .andExpect(status().isAccepted());
        processor.pollOnce(); // FakeLlmClient 로 생성 → REVIEW_REQUESTED

        review(reviewer, id, "APPROVE", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
        publish(admin, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.publishedAt").isNotEmpty());

        // 캐시 evict 확인: 발행 직후 상세가 PUBLISHED
        mvc.perform(get("/api/contents/{id}", id).header("Authorization", creator.bearer()))
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        List<String> transitions = auditLogReader.findByTarget(AuditLogger.TARGET_CONTENT, id).stream()
                .filter(a -> a.getDetail() != null && a.getDetail().containsKey("from"))
                .map(a -> a.getDetail().get("from") + ">" + a.getDetail().get("to"))
                .toList();
        assertThat(transitions).containsExactly(
                "DRAFT>GENERATING", "GENERATING>REVIEW_REQUESTED", "REVIEW_REQUESTED>APPROVED", "APPROVED>PUBLISHED");
        assertThat(jdbc.queryForObject("select count(*) from review where content_id = ?", Integer.class, id))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("승인 전 발행은 400 INVALID_STATUS_TRANSITION, 실패는 롤백돼도 감사 로그에 남는다")
    void 승인_전_발행_400() throws Exception {
        long id = contentIn("REVIEW_REQUESTED");

        publish(admin, id)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));

        assertThat(contentStatus(id)).isEqualTo("REVIEW_REQUESTED");
        List<AuditLog> logs = auditLogReader.findByTarget(AuditLogger.TARGET_CONTENT, id);
        assertThat(logs).extracting(AuditLog::getAction).containsExactly(AuditLogger.ACTION_PUBLISH_FAILED);
        assertThat(logs.get(0).getActorId()).isEqualTo(admin.id());
        assertThat(logs.get(0).getDetail()).containsEntry("status", "REVIEW_REQUESTED");
    }

    @Test
    @DisplayName("반려 사유가 없으면 400 REJECT_REASON_REQUIRED, 상태·이력은 그대로")
    void 반려_사유_필수() throws Exception {
        long id = contentIn("REVIEW_REQUESTED");

        review(reviewer, id, "REJECT", "   ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REJECT_REASON_REQUIRED"));

        assertThat(contentStatus(id)).isEqualTo("REVIEW_REQUESTED");
        assertThat(jdbc.queryForObject("select count(*) from review where content_id = ?", Integer.class, id))
                .isZero();
    }

    @Test
    @DisplayName("반려하면 REJECTED + 사유 저장, 작성자는 새 키로 다시 생성 요청할 수 있다")
    void 반려_후_재생성() throws Exception {
        long id = contentIn("REVIEW_REQUESTED");

        review(reviewer, id, "REJECT", "근거 자료를 보강하세요")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));

        Map<String, Object> row = jdbc.queryForMap(
                "select action, comment, from_status, to_status from review where content_id = ?", id);
        assertThat(row).containsEntry("action", "REJECT").containsEntry("comment", "근거 자료를 보강하세요")
                .containsEntry("from_status", "REVIEW_REQUESTED").containsEntry("to_status", "REJECTED");

        mvc.perform(post("/api/contents/{id}/generate", id)
                        .header("Authorization", creator.bearer()).header("Idempotency-Key", "retry-after-reject"))
                .andExpect(status().isAccepted());
    }

    @Test
    @DisplayName("검수 대기가 아닌 콘텐츠(DRAFT) 승인은 400")
    void 초안_승인_400() throws Exception {
        long id = contentIn("DRAFT");

        review(reviewer, id, "APPROVE", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
    }

    @Test
    @DisplayName("역할 분리: CREATOR·ADMIN 은 검수 403, REVIEWER 는 발행 403 — 403 은 감사 로그에 남는다")
    void 역할_분리_403() throws Exception {
        long id = contentIn("REVIEW_REQUESTED");

        review(creator, id, "APPROVE", null).andExpect(status().isForbidden());
        review(admin, id, "APPROVE", null).andExpect(status().isForbidden());
        publish(reviewer, id).andExpect(status().isForbidden());

        assertThat(contentStatus(id)).isEqualTo("REVIEW_REQUESTED");
        List<AuditLog> denied = auditLogReader.findByActorAndAction(reviewer.id(), AuditLogger.ACTION_ACCESS_DENIED);
        assertThat(denied).hasSize(1);
        assertThat(denied.get(0).getDetail())
                .containsEntry("method", "POST")
                .containsEntry("path", "/api/contents/" + id + "/publish")
                .containsEntry("reason", "ROLE");
    }

    @Test
    @DisplayName("남의 콘텐츠 수정(소유권 위반) 403 도 감사 로그에 NOT_OWNER 로 남는다")
    void 소유권_위반_감사() throws Exception {
        long id = contentIn("DRAFT");
        LoggedIn other = members.login(MemberRole.CREATOR);

        mvc.perform(patch("/api/contents/{id}", id).header("Authorization", other.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"x\",\"version\":0}"))
                .andExpect(status().isForbidden());

        List<AuditLog> denied = auditLogReader.findByActorAndAction(other.id(), AuditLogger.ACTION_ACCESS_DENIED);
        assertThat(denied).singleElement()
                .satisfies(a -> assertThat(a.getDetail()).containsEntry("reason", "NOT_OWNER"));
    }

    // --- helpers ---

    private long createContent() throws Exception {
        String body = mvc.perform(post("/api/contents").header("Authorization", creator.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"t\",\"body\":\"memo\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("id").asLong();
    }

    /** 앞 단계(생성·워커)를 건너뛰고 원하는 상태의 콘텐츠를 바로 만든다. */
    private long contentIn(String status) {
        return jdbc.queryForObject("insert into content (title, body, status, creator_id) values ('t', 'b', ?, ?) "
                + "returning id", Long.class, status, creator.id());
    }

    private ResultActions review(LoggedIn who, long id, String action, String comment) throws Exception {
        Map<String, Object> req = new java.util.HashMap<>();
        req.put("action", action);
        req.put("comment", comment);
        return mvc.perform(post("/api/contents/{id}/review", id).header("Authorization", who.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(req)));
    }

    private ResultActions publish(LoggedIn who, long id) throws Exception {
        return mvc.perform(post("/api/contents/{id}/publish", id).header("Authorization", who.bearer()));
    }

    private String contentStatus(long id) {
        return jdbc.queryForObject("select status from content where id = ?", String.class, id);
    }
}
