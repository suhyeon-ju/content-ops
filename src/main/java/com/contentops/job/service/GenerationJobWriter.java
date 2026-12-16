package com.contentops.job.service;

import com.contentops.common.audit.AuditLogger;
import com.contentops.content.config.ContentCacheConfig;
import com.contentops.content.domain.Content;
import com.contentops.content.domain.ContentStatus;
import com.contentops.content.service.ContentService;
import com.contentops.job.domain.GenerationJob;
import com.contentops.job.domain.GenerationJobRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;

/**
 * 생성 요청의 DB 부분(한 트랜잭션). {@link GenerationRequestService} 와 빈을 나눈 이유:
 * 같은 클래스 안에서 @Transactional 메서드를 부르면 프록시를 거치지 않아 트랜잭션이 안 걸린다.
 * 또 락 해제(finally)가 커밋 "뒤"에 일어나야 하므로, 트랜잭션은 락보다 안쪽에 있어야 한다.
 */
@Component
@RequiredArgsConstructor
class GenerationJobWriter {

    private final ContentService contentService;
    private final GenerationJobRepository jobRepository;
    private final AuditLogger auditLogger;

    /**
     * ① 소유권 ② 같은 키의 기존 job 이 있으면 그대로 반환 ③ 없으면 상태 전이 + job INSERT + 감사 로그를 한 트랜잭션으로.
     * 콘텐츠 상태가 바뀌므로 상세 캐시를 비운다(커밋 뒤 실행 — ContentCacheConfig.transactionAware).
     */
    @CacheEvict(cacheNames = ContentCacheConfig.CONTENT_DETAIL, key = "#contentId")
    @Transactional
    public GenerationResult createOrGet(Long memberId, Long contentId, String idempotencyKey) {
        // 소유권을 먼저 본다. 키를 먼저 찾으면 남의 콘텐츠 id + 추측한 키로 남의 jobId 를 알아낼 수 있다.
        Content content = contentService.findOwnedOrThrow(memberId, contentId);

        // 같은 키 재요청은 상태 전이보다 먼저 확인한다. 이미 GENERATING 이라 전이가 400 으로 막히기 전에 같은 결과를 돌려준다.
        Optional<GenerationJob> existing = jobRepository.findByContentIdAndIdempotencyKey(contentId, idempotencyKey);
        if (existing.isPresent()) {
            return GenerationResult.existing(existing.get());
        }

        ContentStatus from = content.changeStatus(ContentStatus.GENERATING);
        // saveAndFlush: 유니크 위반을 커밋 시점이 아니라 여기서 바로 터뜨려, 아래 감사 로그가 쓸 job id 도 확정한다.
        GenerationJob job = jobRepository.saveAndFlush(GenerationJob.queue(contentId, idempotencyKey));
        auditLogger.record(memberId, AuditLogger.ACTION_STATUS_CHANGED, AuditLogger.TARGET_CONTENT, contentId,
                Map.of("from", from.name(), "to", ContentStatus.GENERATING.name(), "jobId", job.getId()));
        return GenerationResult.created(job);
    }

    @Transactional(readOnly = true)
    public Optional<GenerationResult> findExisting(Long contentId, String idempotencyKey) {
        return jobRepository.findByContentIdAndIdempotencyKey(contentId, idempotencyKey)
                .map(GenerationResult::existing);
    }
}
