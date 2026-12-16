package com.contentops.job;

import com.contentops.auth.domain.MemberRole;
import com.contentops.auth.service.AuthService;
import com.contentops.auth.service.MemberService;
import com.contentops.job.service.GenerationLock;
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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 생성 요청 멱등 처리(Idempotency-Key 유니크 + Redis 락). docker compose up -d postgres redis 상태에서 돈다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("생성 요청 멱등 처리 (유니크 + 분산 락)")
class GenerationRequestIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired MemberService memberService;
    @Autowired AuthService authService;

    TestMembers members;
    LoggedIn creator;

    @BeforeEach
    void setUp() {
        members = new TestMembers(memberService, authService, jdbc);
        creator = members.login(MemberRole.CREATOR);
    }

    @AfterEach
    void cleanUp() {
        members.cleanUp();
    }

    @Test
    @DisplayName("Idempotency-Key 가 없으면 400 IDEMPOTENCY_KEY_REQUIRED, job 은 생기지 않는다")
    void 키_없으면_400() throws Exception {
        long contentId = createContent(creator);

        mvc.perform(post("/api/contents/{id}/generate", contentId).header("Authorization", creator.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
        assertThat(jobCount(contentId)).isZero();
    }

    @Test
    @DisplayName("같은 키 재요청: 첫 번째 202, 두 번째 200 + 같은 jobId, job 은 1건")
    void 같은_키_재요청은_같은_job() throws Exception {
        long contentId = createContent(creator);

        long first = jobId(generate(creator, contentId, "key-A")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("QUEUED")));
        long second = jobId(generate(creator, contentId, "key-A")
                .andExpect(status().isOk()));

        assertThat(second).isEqualTo(first);
        assertThat(jobCount(contentId)).isEqualTo(1);
        assertThat(contentStatus(contentId)).isEqualTo("GENERATING");
    }

    @Test
    @DisplayName("상태 전이와 감사 로그가 함께 남는다(DRAFT → GENERATING 1건)")
    void 전이_감사_로그() throws Exception {
        long contentId = createContent(creator);
        long jobId = jobId(generate(creator, contentId, "key-audit").andExpect(status().isAccepted()));

        Map<String, Object> log = jdbc.queryForMap(
                "select actor_id, action, detail->>'from' as f, detail->>'to' as t, (detail->>'jobId')::bigint as job "
                        + "from audit_log where target_type = 'CONTENT' and target_id = ?", contentId);
        assertThat(log.get("actor_id")).isEqualTo(creator.id());
        assertThat(log.get("action")).isEqualTo("CONTENT_STATUS_CHANGED");
        assertThat(log.get("f")).isEqualTo("DRAFT");
        assertThat(log.get("t")).isEqualTo("GENERATING");
        assertThat(log.get("job")).isEqualTo(jobId);
    }

    @Test
    @DisplayName("서로 다른 콘텐츠·다른 키는 각각 job 이 생긴다")
    void 다른_키는_각각_job() throws Exception {
        long contentA = createContent(creator);
        long contentB = createContent(creator);

        long jobA = jobId(generate(creator, contentA, "key-1").andExpect(status().isAccepted()));
        long jobB = jobId(generate(creator, contentB, "key-2").andExpect(status().isAccepted()));

        assertThat(jobA).isNotEqualTo(jobB);
        assertThat(jobCount(contentA)).isEqualTo(1);
        assertThat(jobCount(contentB)).isEqualTo(1);
    }

    @Test
    @DisplayName("이미 GENERATING 인 콘텐츠에 다른 키로 요청하면 400 INVALID_STATUS_TRANSITION")
    void 생성중_다른_키는_잘못된_전이() throws Exception {
        long contentId = createContent(creator);
        generate(creator, contentId, "key-1").andExpect(status().isAccepted());

        generate(creator, contentId, "key-2")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
        assertThat(jobCount(contentId)).isEqualTo(1);
    }

    @Test
    @DisplayName("다른 요청이 락을 쥐고 있으면 409 GENERATION_IN_PROGRESS, 남의 락은 지우지 않는다")
    void 락_진행중_409() throws Exception {
        long contentId = createContent(creator);
        String lockKey = GenerationLock.key(contentId);
        redis.opsForValue().set(lockKey, "other-request", Duration.ofSeconds(10));
        try {
            generate(creator, contentId, "key-1")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("GENERATION_IN_PROGRESS"));

            assertThat(redis.opsForValue().get(lockKey)).isEqualTo("other-request");
            assertThat(jobCount(contentId)).isZero();
        } finally {
            redis.delete(lockKey);
        }
    }

    @Test
    @DisplayName("요청이 끝나면(성공이든 실패든) 내 락은 바로 풀린다")
    void 요청_후_락_해제() throws Exception {
        long contentId = createContent(creator);

        generate(creator, contentId, "key-1").andExpect(status().isAccepted());
        assertThat(redis.hasKey(GenerationLock.key(contentId))).isFalse();

        generate(creator, contentId, "key-2").andExpect(status().isBadRequest()); // 실패 경로
        assertThat(redis.hasKey(GenerationLock.key(contentId))).isFalse();
    }

    @Test
    @DisplayName("남의 콘텐츠에 생성 요청하면 403, REVIEWER 는 역할부터 403")
    void 남의_콘텐츠_403() throws Exception {
        long contentId = createContent(creator);
        LoggedIn other = members.login(MemberRole.CREATOR);
        LoggedIn reviewer = members.login(MemberRole.REVIEWER);

        generate(other, contentId, "key-1").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        generate(reviewer, contentId, "key-1").andExpect(status().isForbidden());
        assertThat(jobCount(contentId)).isZero();
    }

    @Test
    @DisplayName("생성 요청 뒤 상세 캐시가 비워져 GENERATING 이 보인다")
    void 생성_요청_후_캐시_evict() throws Exception {
        long contentId = createContent(creator);
        mvc.perform(get("/api/contents/{id}", contentId).header("Authorization", creator.bearer()))
                .andExpect(jsonPath("$.status").value("DRAFT"));

        generate(creator, contentId, "key-1").andExpect(status().isAccepted());

        mvc.perform(get("/api/contents/{id}", contentId).header("Authorization", creator.bearer()))
                .andExpect(jsonPath("$.status").value("GENERATING"));
    }

    @Test
    @DisplayName("GET /api/jobs/{id}: QUEUED, attempts 0, 계측값은 아직 없음 / 없는 id 는 404")
    void job_조회() throws Exception {
        long contentId = createContent(creator);
        long jobId = jobId(generate(creator, contentId, "key-1"));

        mvc.perform(get("/api/jobs/{id}", jobId).header("Authorization", creator.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contentId").value(contentId))
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.attempts").value(0))
                .andExpect(jsonPath("$.maxAttempts").value(3))
                .andExpect(jsonPath("$.costUsd").isEmpty())
                .andExpect(jsonPath("$.nextRetryAt").isNotEmpty());
        mvc.perform(get("/api/jobs/{id}", Long.MAX_VALUE).header("Authorization", creator.bearer()))
                .andExpect(status().isNotFound());
    }

    // --- helpers ---

    private long createContent(LoggedIn who) throws Exception {
        String body = mvc.perform(post("/api/contents").header("Authorization", who.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"t\",\"body\":\"b\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("id").asLong();
    }

    private ResultActions generate(LoggedIn who, long contentId, String key) throws Exception {
        MockHttpServletRequestBuilder req = post("/api/contents/{id}/generate", contentId)
                .header("Authorization", who.bearer())
                .header("Idempotency-Key", key);
        return mvc.perform(req);
    }

    private long jobId(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString()).get("jobId").asLong();
    }

    private int jobCount(long contentId) {
        return jdbc.queryForObject("select count(*) from generation_job where content_id = ?", Integer.class, contentId);
    }

    private String contentStatus(long contentId) {
        return jdbc.queryForObject("select status from content where id = ?", String.class, contentId);
    }
}
