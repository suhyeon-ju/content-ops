-- ContentOps V1: 6개 테이블 + 4개 인덱스
-- 스키마 변경은 이 파일을 고치지 않고 V2__xxx.sql 로 이어서 남긴다(Flyway 체크섬).

-- 회원: 구글 OAuth2 로그인 기준. role = CREATOR / REVIEWER / ADMIN
create table member (
    id          bigserial   primary key,
    email       varchar(255) not null unique,
    name        varchar(100) not null,
    role        varchar(20)  not null default 'CREATOR',
    provider    varchar(20)  not null default 'GOOGLE',
    provider_id varchar(100),
    created_at  timestamptz  not null default now(),
    updated_at  timestamptz  not null default now()
);

-- 콘텐츠: status 는 ContentStatus enum 의 이름을 그대로 저장한다.
-- version 은 수정 시 낙관적 락(@Version)에 쓴다.
create table content (
    id           bigserial    primary key,
    title        varchar(200) not null,
    body         text,
    status       varchar(30)  not null default 'DRAFT',
    creator_id   bigint       not null references member (id),
    published_at timestamptz,
    version      bigint       not null default 0,
    created_at   timestamptz  not null default now(),
    updated_at   timestamptz  not null default now()
);

-- 생성 작업: 중복 요청의 최종 방어선은 idempotency_key 유니크 제약이다.
-- 재시도는 status = RETRYING, next_retry_at 이 지난 job 을 워커가 집어간다.
create table generation_job (
    id                bigserial     primary key,
    content_id        bigint        not null references content (id),
    idempotency_key   varchar(100)  not null unique,
    status            varchar(30)   not null default 'QUEUED',
    attempts          int           not null default 0,
    max_attempts      int           not null default 3,
    prompt            text,
    output            text,
    prompt_tokens     int,
    completion_tokens int,
    cost_usd          numeric(12,6),
    latency_ms        int,
    error_code        varchar(50),
    next_retry_at     timestamptz,
    created_at        timestamptz   not null default now(),
    updated_at        timestamptz   not null default now()
);

-- 검수 이력: 승인/반려 한 건이 곧 상태 전이 한 건이다.
create table review (
    id          bigserial   primary key,
    content_id  bigint      not null references content (id),
    reviewer_id bigint      not null references member (id),
    action      varchar(20) not null,
    comment     varchar(1000),
    from_status varchar(30) not null,
    to_status   varchar(30) not null,
    created_at  timestamptz not null default now()
);

-- 감사 로그: 누가·언제·무엇을 어떤 상태로 바꿨는지. detail 은 자유 형식(jsonb).
create table audit_log (
    id          bigserial    primary key,
    actor_id    bigint,
    action      varchar(50)  not null,
    target_type varchar(30)  not null,
    target_id   bigint,
    detail      jsonb,
    ip          varchar(45),
    created_at  timestamptz  not null default now()
);

-- 자산: MinIO presigned URL 로 올린 파일의 메타데이터만 DB 에 남긴다.
create table asset (
    id           bigserial    primary key,
    content_id   bigint       not null references content (id),
    s3_key       varchar(500) not null unique,
    content_type varchar(100) not null,
    bytes        bigint,
    created_at   timestamptz  not null default now()
);

-- 인덱스 4개
create index idx_content_status_created  on content (status, created_at desc);
create index idx_job_status_next_retry   on generation_job (status, next_retry_at);
create index idx_review_content          on review (content_id);
create index idx_audit_created           on audit_log (created_at);
