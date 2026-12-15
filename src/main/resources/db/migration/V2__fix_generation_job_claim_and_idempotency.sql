-- V2: Day 1 리뷰에서 찾은 generation_job 결함 2건 수정 (docs/troubleshooting.md #2, #3)
-- V1 은 이미 적용됐으므로 고치지 않고 이 파일로 이어서 바꾼다(Flyway 체크섬).

-- [#2] 워커 클레임 쿼리는 next_retry_at <= now() 로 집는다.
-- NULL 이면 비교 결과가 NULL(참 아님)이라 job 이 영원히 집히지 않는다.
-- 앱 코드가 값을 빠뜨려도 DB 가 막도록 기본값 + NOT NULL 로 강제한다.
update generation_job set next_retry_at = created_at where next_retry_at is null;
alter table generation_job alter column next_retry_at set default now();
alter table generation_job alter column next_retry_at set not null;

-- [#3] 멱등 키는 "같은 콘텐츠에 대한 같은 요청"을 식별한다. 테이블 전역 unique 면
-- 다른 콘텐츠가 우연히 같은 키를 보낼 때 남의 jobId 를 돌려주거나 정상 요청이 막힌다.
-- 범위를 콘텐츠 단위로 좁힌다(생성 요청은 콘텐츠 소유자만 하므로 요청자 범위와도 같다).
alter table generation_job drop constraint generation_job_idempotency_key_key;
alter table generation_job
    add constraint uk_job_content_idempotency unique (content_id, idempotency_key);
