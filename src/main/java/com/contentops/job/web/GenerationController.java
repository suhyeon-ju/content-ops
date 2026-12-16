package com.contentops.job.web;

import com.contentops.job.service.GenerationRequestService;
import com.contentops.job.service.GenerationResult;
import com.contentops.job.service.JobQueryService;
import com.contentops.job.web.dto.GenerationResponse;
import com.contentops.job.web.dto.JobResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@Profile("api") // worker 파드는 같은 이미지라도 API 를 열지 않는다(health 만)
@RestController
@RequiredArgsConstructor
public class GenerationController {

    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final GenerationRequestService generationRequestService;
    private final JobQueryService jobQueryService;

    /**
     * 202: 새 job 을 큐에 넣었다(결과는 /api/jobs/{id} 로 확인). 200: 같은 키의 재요청이라 기존 job 을 돌려준다.
     * required=false 인 이유: 헤더가 없을 때 Spring 기본 400(VALIDATION_FAILED) 대신 IDEMPOTENCY_KEY_REQUIRED 를 주려고.
     */
    @PostMapping("/api/contents/{id}/generate")
    @PreAuthorize("hasRole('CREATOR')")
    public ResponseEntity<GenerationResponse> generate(@AuthenticationPrincipal Jwt jwt,
                                                       @PathVariable Long id,
                                                       @RequestHeader(value = IDEMPOTENCY_KEY, required = false)
                                                       String idempotencyKey) {
        GenerationResult result = generationRequestService.request(
                Long.valueOf(jwt.getSubject()), id, idempotencyKey);
        HttpStatus status = result.created() ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(status).body(GenerationResponse.from(result));
    }

    @GetMapping("/api/jobs/{id}")
    public JobResponse job(@PathVariable Long id) {
        return jobQueryService.get(id);
    }
}
