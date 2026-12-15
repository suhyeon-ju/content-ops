package com.contentops.job;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V2 마이그레이션이 실제 Postgres 에서 의도대로 동작하는지 고정한다.
 * docker compose up -d postgres redis 상태에서 돈다. 각 테스트는 롤백된다.
 */
@SpringBootTest
@Transactional
@DisplayName("generation_job 스키마 (V2)")
class GenerationJobSchemaTest {

    @Autowired
    JdbcTemplate jdbc;

    long contentA;
    long contentB;

    @BeforeEach
    void setUp() {
        long memberId = jdbc.queryForObject(
                "insert into member (email, name) values ('schema-test@example.com', 'tester') returning id",
                Long.class);
        contentA = insertContent(memberId);
        contentB = insertContent(memberId);
    }

    @Test
    @DisplayName("next_retry_at 없이 넣은 QUEUED job 도 워커 클레임 쿼리에 잡힌다")
    void next_retry_at_없이_넣어도_클레임된다() {
        long jobId = insertJob(contentA, "key-1");

        // CLAUDE.md 5장 ③ 클레임 쿼리와 같은 조건. 다른 데이터와 섞이지 않게 id 로 한정한다.
        List<Long> claimed = jdbc.queryForList("""
                select id from generation_job
                where status in ('QUEUED', 'RETRYING') and next_retry_at <= now() and id = ?
                order by next_retry_at
                limit 10
                for update skip locked
                """, Long.class, jobId);

        assertThat(claimed).containsExactly(jobId);
    }

    @Test
    @DisplayName("같은 콘텐츠에 같은 Idempotency-Key 를 두 번 넣으면 유니크 위반이다")
    void 같은_콘텐츠_같은_키는_막힌다() {
        insertJob(contentA, "dup-key");

        assertThatThrownBy(() -> insertJob(contentA, "dup-key"))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    @DisplayName("다른 콘텐츠는 같은 Idempotency-Key 를 써도 각자 job 이 생긴다")
    void 다른_콘텐츠는_같은_키를_써도_된다() {
        long jobA = insertJob(contentA, "shared-key");
        long jobB = insertJob(contentB, "shared-key");

        assertThat(jobA).isNotEqualTo(jobB);
    }

    private long insertContent(long memberId) {
        return jdbc.queryForObject(
                "insert into content (title, creator_id) values ('t', ?) returning id", Long.class, memberId);
    }

    private long insertJob(long contentId, String key) {
        return jdbc.queryForObject(
                "insert into generation_job (content_id, idempotency_key) values (?, ?) returning id",
                Long.class, contentId, key);
    }
}
