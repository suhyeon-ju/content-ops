package com.contentops.job.worker;

/**
 * 클레임 트랜잭션이 끝난 뒤 LLM 호출에 넘기는 값. 엔티티 대신 값만 넘긴다 —
 * 트랜잭션 밖에서 엔티티를 들고 다니면 지연 로딩·dirty checking 이 언제 일어나는지 흐려진다.
 */
public record ClaimedJob(Long jobId, Long contentId, String prompt) {
}
