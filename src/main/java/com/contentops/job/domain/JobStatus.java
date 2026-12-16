package com.contentops.job.domain;

/**
 * generation_job 상태. 재시도 여부·횟수는 콘텐츠가 아니라 job 이 갖는다(콘텐츠는 그동안 GENERATING 유지).
 * Day 3 에서는 QUEUED 로 만들기만 하고, 나머지 전이는 Day 4 워커가 한다.
 */
public enum JobStatus {
    QUEUED,
    RUNNING,
    RETRYING,
    SUCCEEDED,
    FAILED
}
