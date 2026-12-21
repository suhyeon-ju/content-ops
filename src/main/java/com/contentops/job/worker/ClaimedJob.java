package com.contentops.job.worker;

/**
 * 클레임 트랜잭션이 끝난 뒤 LLM 호출에 넘기는 값. 엔티티 대신 값만 넘긴다 —
 * 트랜잭션 밖에서 엔티티를 들고 다니면 지연 로딩·dirty checking 이 언제 일어나는지 흐려진다.
 * attempts 는 펜싱 토큰이다 — 결과 저장 때 이 값이 DB 와 같아야 내 클레임이 아직 유효하다.
 */
public record ClaimedJob(Long jobId, Long contentId, String prompt, int attempts) {
}
