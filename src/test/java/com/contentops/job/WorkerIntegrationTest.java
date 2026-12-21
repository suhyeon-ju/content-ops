package com.contentops.job;

import com.contentops.auth.domain.MemberRole;
import com.contentops.auth.service.AuthService;
import com.contentops.auth.service.MemberService;
import com.contentops.job.llm.LlmClient;
import com.contentops.job.llm.LlmException;
import com.contentops.job.llm.LlmResult;
import com.contentops.job.worker.ClaimedJob;
import com.contentops.job.worker.JobPoller;
import com.contentops.job.worker.JobProcessor;
import com.contentops.job.worker.JobTransactions;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 워커: 클레임(SKIP LOCKED) → LLM 호출(트랜잭션 밖) → 결과·재시도·계측 저장.
 * 스케줄러(JobPoller)는 worker 프로파일에만 있어 이 테스트에서는 돌지 않는다. pollOnce() 를 직접 불러 타이밍을 통제한다.
 * docker compose up -d postgres redis 상태에서 돈다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("워커 (클레임·재시도·계측)")
class WorkerIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberService memberService;
    @Autowired AuthService authService;
    @Autowired JobProcessor processor;
    @Autowired JobTransactions transactions;
    @Autowired ControllableLlmClient llm;
    @Autowired ApplicationContext context;

    TestMembers members;
    LoggedIn creator;

    @BeforeEach
    void setUp() {
        members = new TestMembers(memberService, authService, jdbc);
        creator = members.login(MemberRole.CREATOR);
    }

    @AfterEach
    void cleanUp() {
        llm.failWith(null);
        members.cleanUp();
    }

    @Test
    @DisplayName("성공: job SUCCEEDED + 토큰·비용·지연 저장, 콘텐츠 REVIEW_REQUESTED + 생성 본문, 감사 로그 2건")
    void 성공_흐름() throws Exception {
        long contentId = createContent();
        long jobId = requestGeneration(contentId, "key-ok");
        // 상세를 한 번 읽어 GENERATING 을 캐시에 올려 둔다(완료 후 evict 확인용)
        detail(contentId).andExpect(jsonPath("$.status").value("GENERATING"));

        processor.pollOnce();

        Map<String, Object> job = job(jobId);
        assertThat(job.get("status")).isEqualTo("SUCCEEDED");
        assertThat(job.get("attempts")).isEqualTo(1);
        assertThat(job.get("prompt_tokens")).isEqualTo(120);
        assertThat(job.get("completion_tokens")).isEqualTo(80);
        assertThat(job.get("cost_usd")).isNotNull();
        assertThat((Integer) job.get("latency_ms")).isGreaterThanOrEqualTo(0);
        assertThat((String) job.get("prompt")).contains("제목: t");

        detail(contentId)
                .andExpect(jsonPath("$.status").value("REVIEW_REQUESTED"))
                .andExpect(jsonPath("$.body").value("generated body"));
        assertThat(auditTransitions(contentId)).containsExactly("DRAFT>GENERATING", "GENERATING>REVIEW_REQUESTED");
    }

    @Test
    @DisplayName("재시도 가능한 실패 3번: RETRYING → RETRYING → FAILED, 그동안 콘텐츠는 GENERATING, 마지막에 FAILED")
    void 재시도_후_최종_실패() throws Exception {
        long contentId = createContent();
        long jobId = requestGeneration(contentId, "key-fail");
        llm.failWith(new LlmException("LLM_TIMEOUT", true, "test"));

        processor.pollOnce();
        Map<String, Object> first = job(jobId);
        assertThat(first.get("status")).isEqualTo("RETRYING");
        assertThat(first.get("attempts")).isEqualTo(1);
        assertThat(secondsUntil((Timestamp) first.get("next_retry_at"))).isBetween(0L, 2L);
        assertThat(contentStatus(contentId)).isEqualTo("GENERATING");

        // 백오프가 끝나기 전에는 다시 집지 않는다
        processor.pollOnce();
        assertThat(job(jobId).get("attempts")).isEqualTo(1);

        makeDueNow(jobId);
        processor.pollOnce();
        Map<String, Object> second = job(jobId);
        assertThat(second.get("status")).isEqualTo("RETRYING");
        assertThat(second.get("attempts")).isEqualTo(2);
        assertThat(secondsUntil((Timestamp) second.get("next_retry_at"))).isBetween(2L, 4L);

        makeDueNow(jobId);
        processor.pollOnce();
        Map<String, Object> last = job(jobId);
        assertThat(last.get("status")).isEqualTo("FAILED");
        assertThat(last.get("attempts")).isEqualTo(3);
        assertThat(last.get("error_code")).isEqualTo("LLM_TIMEOUT");
        assertThat(contentStatus(contentId)).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("재시도 불가능한 실패는 1번 만에 FAILED (LLM 비용을 더 쓰지 않는다)")
    void 재시도_불가_즉시_실패() throws Exception {
        long contentId = createContent();
        long jobId = requestGeneration(contentId, "key-400");
        llm.failWith(new LlmException("LLM_CLIENT_ERROR_400", false, "test"));

        processor.pollOnce();

        assertThat(job(jobId).get("status")).isEqualTo("FAILED");
        assertThat(job(jobId).get("attempts")).isEqualTo(1);
        assertThat(llm.calls()).isEqualTo(1);
        assertThat(contentStatus(contentId)).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("워커 2개가 동시에 클레임해도 같은 job 을 두 번 집지 않는다 (job 20건)")
    void 동시_클레임_중복_없음() throws Exception {
        List<Long> myJobs = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            myJobs.add(insertGeneratingJob("concurrent-" + i));
        }

        CountDownLatch start = new CountDownLatch(1);
        Callable<List<Long>> worker = () -> {
            start.await();
            List<Long> mine = new ArrayList<>();
            List<ClaimedJob> batch;
            // 배치 5건씩 더 이상 없을 때까지 — 두 워커가 같은 행 집합을 놓고 여러 번 부딪히게 한다
            while (!(batch = transactions.claim(5)).isEmpty()) {
                batch.forEach(c -> mine.add(c.jobId()));
            }
            return mine;
        };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<List<Long>> a = pool.submit(worker);
            Future<List<Long>> b = pool.submit(worker);
            start.countDown();
            List<Long> claimedA = a.get();
            List<Long> claimedB = b.get();

            List<Long> all = new ArrayList<>(claimedA);
            all.addAll(claimedB);
            assertThat(Collections.disjoint(claimedA, claimedB)).as("두 워커가 같은 job 을 집음").isTrue();
            assertThat(all).doesNotHaveDuplicates().containsAll(myJobs);
            assertThat(myJobs).allSatisfy(id -> assertThat(job(id).get("status")).isEqualTo("RUNNING"));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("워커가 클레임 후 죽으면: 리스가 지난 RUNNING job 을 회수(LEASE_EXPIRED, RETRYING)하고 다음 폴링에서 성공")
    void 죽은_워커의_job_회수() throws Exception {
        long contentId = createContent();
        long jobId = requestGeneration(contentId, "key-dead-worker");
        // 워커 A 가 집고 LLM 호출 전에 죽었다 — 결과를 남기지 않는다
        assertThat(transactions.claim(10)).extracting(ClaimedJob::jobId).contains(jobId);
        assertThat(secondsUntil((Timestamp) job(jobId).get("next_retry_at"))).as("리스 600초").isBetween(590L, 600L);

        // 리스 전에는 회수하지 않는다(살아 있는 워커의 job 을 뺏지 않음)
        processor.pollOnce();
        assertThat(job(jobId).get("status")).isEqualTo("RUNNING");

        makeDueNow(jobId);
        processor.pollOnce();
        Map<String, Object> recovered = job(jobId);
        assertThat(recovered.get("status")).isEqualTo("RETRYING");
        assertThat(recovered.get("attempts")).isEqualTo(1);
        assertThat(recovered.get("error_code")).isEqualTo("LEASE_EXPIRED");
        assertThat(contentStatus(contentId)).isEqualTo("GENERATING");

        makeDueNow(jobId);
        processor.pollOnce();
        assertThat(job(jobId).get("status")).isEqualTo("SUCCEEDED");
        assertThat(contentStatus(contentId)).isEqualTo("REVIEW_REQUESTED");
    }

    @Test
    @DisplayName("펜싱: 리스가 지나 회수된 뒤 늦게 돌아온 워커의 결과·실패는 버린다 (결과 중복 저장 0건)")
    void 늦게_돌아온_워커_펜싱() throws Exception {
        long contentId = createContent();
        long jobId = requestGeneration(contentId, "key-slow-worker");
        ClaimedJob slow = transactions.claim(10).stream()
                .filter(c -> c.jobId() == jobId).findFirst().orElseThrow();

        // 느린 워커 A 가 LLM 을 기다리는 사이 리스가 지나 회수 → 워커 B 가 다시 집는다
        makeDueNow(jobId);
        transactions.claim(10);
        makeDueNow(jobId);
        ClaimedJob fresh = transactions.claim(10).stream()
                .filter(c -> c.jobId() == jobId).findFirst().orElseThrow();
        assertThat(fresh.attempts()).isEqualTo(slow.attempts() + 1);

        assertThat(transactions.complete(slow, new LlmResult("late body", 1, 1), 99_000)).isEmpty();
        assertThat(transactions.fail(slow, "LLM_TIMEOUT", true)).isFalse();
        assertThat(job(jobId).get("status")).isEqualTo("RUNNING");
        assertThat(job(jobId).get("output")).isNull();

        assertThat(transactions.complete(fresh, new LlmResult("generated body", 120, 80), 100)).isPresent();
        assertThat(job(jobId).get("status")).isEqualTo("SUCCEEDED");
        assertThat(job(jobId).get("latency_ms")).isEqualTo(100);
        assertThat(auditTransitions(contentId)).containsExactly("DRAFT>GENERATING", "GENERATING>REVIEW_REQUESTED");
    }

    @Test
    @DisplayName("기본 프로파일(local, api)에서는 폴러 빈이 없다 — 워커는 worker 프로파일에서만 돈다")
    void 폴러는_worker_프로파일에만() {
        assertThat(context.getBeansOfType(JobPoller.class)).isEmpty();
    }

    // --- helpers ---

    private long createContent() throws Exception {
        String body = mvc.perform(post("/api/contents").header("Authorization", creator.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"t\",\"body\":\"memo\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("id").asLong();
    }

    private long requestGeneration(long contentId, String key) throws Exception {
        String body = mvc.perform(post("/api/contents/{id}/generate", contentId)
                        .header("Authorization", creator.bearer())
                        .header("Idempotency-Key", key))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("jobId").asLong();
    }

    private org.springframework.test.web.servlet.ResultActions detail(long contentId) throws Exception {
        return mvc.perform(get("/api/contents/{id}", contentId).header("Authorization", creator.bearer()));
    }

    /** API 를 거치지 않고 GENERATING 콘텐츠 + QUEUED job 을 만든다(동시성 테스트 준비 속도용). */
    private long insertGeneratingJob(String key) {
        long contentId = jdbc.queryForObject(
                "insert into content (title, status, creator_id) values ('c', 'GENERATING', ?) returning id",
                Long.class, creator.id());
        return jdbc.queryForObject(
                "insert into generation_job (content_id, idempotency_key) values (?, ?) returning id",
                Long.class, contentId, key);
    }

    private Map<String, Object> job(long jobId) {
        return jdbc.queryForMap("select * from generation_job where id = ?", jobId);
    }

    private String contentStatus(long contentId) {
        return jdbc.queryForObject("select status from content where id = ?", String.class, contentId);
    }

    private void makeDueNow(long jobId) {
        jdbc.update("update generation_job set next_retry_at = now() where id = ?", jobId);
    }

    private static long secondsUntil(Timestamp t) {
        return Math.round((t.toInstant().toEpochMilli() - Instant.now().toEpochMilli()) / 1000.0);
    }

    private List<String> auditTransitions(long contentId) {
        return jdbc.queryForList("select (detail->>'from') || '>' || (detail->>'to') from audit_log "
                + "where target_type = 'CONTENT' and target_id = ? order by id", String.class, contentId);
    }

    // --- 실패를 주입할 수 있는 LLM. 기본은 성공. ---

    @TestConfiguration
    static class LlmStubConfig {
        @Bean
        @Primary
        ControllableLlmClient controllableLlmClient() {
            return new ControllableLlmClient();
        }
    }

    static class ControllableLlmClient implements LlmClient {
        private volatile LlmException failure;
        private volatile int calls;

        void failWith(LlmException e) {
            this.failure = e;
            this.calls = 0;
        }

        int calls() {
            return calls;
        }

        @Override
        public LlmResult generate(String prompt) {
            calls++;
            if (failure != null) {
                throw failure;
            }
            return new LlmResult("generated body", 120, 80);
        }
    }
}
