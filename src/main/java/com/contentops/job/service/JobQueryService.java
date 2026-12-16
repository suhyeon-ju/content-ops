package com.contentops.job.service;

import com.contentops.common.error.BusinessException;
import com.contentops.common.error.ErrorCode;
import com.contentops.job.domain.GenerationJobRepository;
import com.contentops.job.web.dto.JobResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class JobQueryService {

    private final GenerationJobRepository jobRepository;

    /**
     * 계약(6장)상 로그인한 사용자 누구나 조회한다. 콘텐츠 상세도 로그인만 요구하므로 같은 범위로 맞췄다.
     * 캐시하지 않는다 — 클라이언트가 상태가 바뀌는지 보려고 반복 조회하는 대상이라 60초 캐시는 오히려 해가 된다.
     */
    @Transactional(readOnly = true)
    public JobResponse get(Long jobId) {
        return jobRepository.findById(jobId)
                .map(JobResponse::from)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "작업을 찾을 수 없습니다."));
    }
}
