package com.contentops.metrics.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 하루치 생성 job 집계. 날짜는 job 생성(요청) 시각 기준, Asia/Seoul.
 * failureRate = failed / (succeeded + failed). 끝난 job 이 없으면 null(0% 와 "아직 모름"을 구분).
 */
public record DailyCostMetric(
        LocalDate date,
        long jobs,
        long succeeded,
        long failed,
        long inProgress,
        long promptTokens,
        long completionTokens,
        BigDecimal costUsd,
        Double avgLatencyMs,
        Double failureRate) {
}
