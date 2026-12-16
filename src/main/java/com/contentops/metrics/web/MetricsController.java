package com.contentops.metrics.web;

import com.contentops.metrics.service.CostMetricsService;
import com.contentops.metrics.web.dto.DailyCostMetric;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@Profile("api")
@RestController
@RequiredArgsConstructor
public class MetricsController {

    private final CostMetricsService costMetricsService;

    /** from·to 는 yyyy-MM-dd, 양 끝 포함. 비용 정보라 ADMIN 만. */
    @GetMapping("/api/admin/metrics/costs")
    @PreAuthorize("hasRole('ADMIN')")
    public List<DailyCostMetric> costs(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return costMetricsService.daily(from, to);
    }
}
