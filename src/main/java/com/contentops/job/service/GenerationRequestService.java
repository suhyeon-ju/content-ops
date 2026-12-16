package com.contentops.job.service;

import com.contentops.common.error.BusinessException;
import com.contentops.common.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 생성 요청의 2중 방어(CLAUDE.md 5장 ②). 순서: 키 확인 → Redis 락 → (트랜잭션) job INSERT → 락 해제.
 * 락 = 성능 장치(동시 중복을 DB 전에 차단), 유니크 = 정합성 장치(락이 뚫려도 job 은 1건).
 * 이 클래스는 일부러 @Transactional 이 없다. 락 해제가 커밋 뒤에 와야 다음 요청이 커밋된 job 을 본다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GenerationRequestService {

    static final int MAX_KEY_LENGTH = 100; // generation_job.idempotency_key varchar(100)

    private final GenerationLock lock;
    private final GenerationJobWriter writer;

    public GenerationResult request(Long memberId, Long contentId, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REQUIRED);
        }
        if (idempotencyKey.length() > MAX_KEY_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Idempotency-Key: " + MAX_KEY_LENGTH + "자 이하여야 합니다.");
        }

        String token = lock.tryAcquire(contentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.GENERATION_IN_PROGRESS));
        try {
            return writer.createOrGet(memberId, contentId, idempotencyKey);
        } catch (DataIntegrityViolationException e) {
            // 락 TTL(10초)이 지난 뒤 같은 키가 동시에 들어오면 둘 다 "기존 job 없음"을 보고 INSERT 할 수 있다.
            // 그때 늦은 쪽은 유니크 위반으로 롤백되고, 여기서 먼저 커밋된 job 을 찾아 같은 결과를 돌려준다.
            log.info("idempotency unique violation, returning existing job contentId={}", contentId);
            return writer.findExisting(contentId, idempotencyKey).orElseThrow(() -> e);
        } finally {
            // TTL 은 앱이 죽었을 때의 최종 안전장치이고, 정상 경로에서는 여기서 바로 푼다.
            lock.release(contentId, token);
        }
    }
}
