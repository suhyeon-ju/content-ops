-- V4: 비용 집계(GET /api/admin/metrics/costs)는 generation_job 을 created_at 기간으로 자른다.
-- 기존 인덱스(status, next_retry_at)는 워커 클레임용이라 이 조건에 쓰이지 않아 전체 스캔이 된다.
create index idx_job_created_at on generation_job (created_at);
