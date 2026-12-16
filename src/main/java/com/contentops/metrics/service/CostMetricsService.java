package com.contentops.metrics.service;

import com.contentops.common.error.BusinessException;
import com.contentops.common.error.ErrorCode;
import com.contentops.metrics.web.dto.DailyCostMetric;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 일별 토큰·비용·평균 지연·실패율. 집계는 DB(group by)에서 한다 — 행을 앱으로 끌어와 합치면 기간이 길수록 메모리·전송량이 커진다.
 * JPA 대신 JdbcTemplate: 엔티티가 아니라 집계 결과(행 → record)라 SQL 을 그대로 보이는 편이 읽기 쉽다.
 */
@Service
@RequiredArgsConstructor
public class CostMetricsService {

    /** 사내 리포트는 한국 날짜 기준. DB 는 UTC(timestamptz)로 저장하므로 날짜를 자를 때만 변환한다. */
    public static final ZoneId REPORT_ZONE = ZoneId.of("Asia/Seoul");
    static final long MAX_DAYS = 92; // 한 분기. 무제한 기간 조회로 DB 를 오래 붙잡지 않게.

    private static final String SQL = """
            select (created_at at time zone 'Asia/Seoul')::date            as day,
                   count(*)                                              as jobs,
                   count(*) filter (where status = 'SUCCEEDED')          as succeeded,
                   count(*) filter (where status = 'FAILED')             as failed,
                   coalesce(sum(prompt_tokens), 0)                       as prompt_tokens,
                   coalesce(sum(completion_tokens), 0)                   as completion_tokens,
                   coalesce(sum(cost_usd), 0)                            as cost_usd,
                   avg(latency_ms) filter (where status = 'SUCCEEDED')   as avg_latency_ms
            from generation_job
            where created_at >= ? and created_at < ?
            group by 1
            order by 1
            """;

    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public List<DailyCostMetric> daily(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "from 은 to 보다 늦을 수 없습니다.");
        }
        if (ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "기간은 최대 " + MAX_DAYS + "일입니다.");
        }
        // [from 00:00, to+1 00:00) 반열린 구간 — 경계 시각이 두 날짜에 중복 집계되지 않는다.
        Timestamp start = Timestamp.from(from.atStartOfDay(REPORT_ZONE).toInstant());
        Timestamp end = Timestamp.from(to.plusDays(1).atStartOfDay(REPORT_ZONE).toInstant());

        return jdbc.query(SQL, (rs, i) -> {
            long jobs = rs.getLong("jobs");
            long succeeded = rs.getLong("succeeded");
            long failed = rs.getLong("failed");
            BigDecimal avg = rs.getBigDecimal("avg_latency_ms");
            long finished = succeeded + failed;
            return new DailyCostMetric(
                    rs.getObject("day", LocalDate.class),
                    jobs, succeeded, failed, jobs - finished,
                    rs.getLong("prompt_tokens"), rs.getLong("completion_tokens"),
                    rs.getBigDecimal("cost_usd"),
                    avg == null ? null : avg.doubleValue(),
                    finished == 0 ? null : (double) failed / finished);
        }, start, end);
    }
}
