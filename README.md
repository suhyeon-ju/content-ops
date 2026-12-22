# ContentOps — AI 콘텐츠 검수·발행 백오피스

콘텐츠를 **LLM으로 생성(GENERATING)** → **사람이 검수(HITL)** → **발행(PUBLISHED)** 하는 백오피스 API.  
Spring Boot 3.5 / Java 17 / PostgreSQL 16 / Redis 7 / MinIO(S3 호환) / Docker / Kubernetes(kind)

![Java](https://img.shields.io/badge/Java-17-007396?style=flat-square&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.5.16-6DB33F?style=flat-square&logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?style=flat-square&logo=postgresql&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-7-DC382D?style=flat-square&logo=redis&logoColor=white)
![Flyway](https://img.shields.io/badge/Flyway-V1~V4-CC0200?style=flat-square&logo=flyway&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-multi--stage-2496ED?style=flat-square&logo=docker&logoColor=white)
![kind](https://img.shields.io/badge/kind-v0.33.0-326CE5?style=flat-square&logo=kubernetes&logoColor=white)
![Tests](https://img.shields.io/badge/tests-92_passed-1a7f37?style=flat-square)
[![CI](https://github.com/suhyeon-ju/content-ops/actions/workflows/ci.yml/badge.svg)](https://github.com/suhyeon-ju/content-ops/actions/workflows/ci.yml)

> 개인 프로젝트 · 기준 `main` `56b3d6b` (2026-12-21) · Day 6 완료, Day 7 예정

---

## 프로젝트 목적

단순 CRUD가 아니라, 백엔드에서 면접에 자주 나오는 세 가지 질문을 실제로 구현하고 실행으로 확인하는 데 목적이 있다.

1. **중복 요청·중복 실행을 어떻게 막는가** — `Idempotency-Key` 유니크 제약 + Redis 분산 락, 워커 `FOR UPDATE SKIP LOCKED` 클레임
2. **외부 LLM 호출의 지연·실패·비용을 어떻게 다루는가** — 트랜잭션 밖 호출, 지수 백오프 재시도, 토큰·비용·지연 계측
3. **상태가 있는 도메인에서 잘못된 전이와 권한 위반을 어떻게 막는가** — `ContentStatus` 전이표 한 곳, RBAC + 소유권 확인, `audit_log`

### 핵심 워크플로우

```text
DRAFT ──generate──▶ GENERATING ──success──▶ REVIEW_REQUESTED ──approve──▶ APPROVED ──publish──▶ PUBLISHED
                        │                          │
                        └── 3회 실패 ──▶ FAILED     └──reject──▶ REJECTED ──generate──▶ GENERATING
```

- 재시도 중에도 콘텐츠는 `GENERATING`을 유지한다. 재시도 여부·횟수는 `generation_job`이 가진다.
- 상태 전이는 `Content.changeStatus()` 한 곳에서만 일어나고, 위반은 `400 INVALID_STATUS_TRANSITION`이다.
- `generation_job` 상태: `QUEUED → RUNNING → SUCCEEDED` / `RUNNING → RETRYING → …` / `FAILED`
- 역할은 위계 없이 분리한다: `CREATOR`(초안 생성·수정·생성 요청·자산 업로드) / `REVIEWER`(승인·반려) / `ADMIN`(발행·비용 집계)

---

## 아키텍처

![Architecture](docs/images/architecture.svg)

- **같은 이미지, 다른 프로파일**로 `api`와 `worker`를 배포한다. 서비스를 쪼개지 않는다.
  - `api`(`prod,api` / `:8080`) — 웹 요청(콘텐츠·검수·승인·발행·집계). 컨트롤러는 `@Profile("api")`
  - `worker`(`prod,worker` / `:8081`) — 3초마다 job 폴링, LLM 호출, 재시도. 폴러는 `@Profile("worker")`, 엔드포인트는 health만 노출
- **외부 의존은 인터페이스 뒤로 격리**한다. `LlmClient`(`FakeLlmClient` 기본 / `GeminiLlmClient`), `AssetStorage`(`S3AssetStorage`). 키 없이도 테스트·CI가 돌아간다.
- 요청 경로: `HTTP Client → Ingress(nginx, kind) → Service(contentops-api) → API Pod ×2 → PostgreSQL 16 / Redis 7 / MinIO`
- `Worker Pod ×1`은 PostgreSQL을 폴링한다. API가 만든 `generation_job`을 집어 LLM 결과를 저장한다.

---

## DB ERD

![ERD](docs/images/erd.svg)

| 테이블 | 역할 | 주요 제약 |
|---|---|---|
| `member` | 구글 OAuth2 회원, 역할 | `email` UNIQUE, `(provider, provider_id)` UNIQUE [V3] |
| `content` | 콘텐츠 본문·상태, `@Version` 낙관적 락 | `creator_id → member`, `INDEX (status, created_at desc)` |
| `generation_job` | 비동기 생성 작업·재시도·비용 | `content_id → content`, `(content_id, idempotency_key)` UNIQUE [V2], `INDEX (status, next_retry_at)`, `INDEX (created_at)` [V4] |
| `review` | 승인·반려 이력 | `content_id → content`, `reviewer_id → member`, `INDEX (content_id)` |
| `audit_log` | 상태 전이·승인/반려·발행·403 감사 | `actor_id`는 `member.id` 논리 참조(FK 없음), `detail jsonb`, `INDEX (created_at)` |
| `asset` | MinIO 업로드 자산 메타데이터 | `content_id → content`, `s3_key` UNIQUE |

스키마는 Flyway 마이그레이션(`V1__init.sql` ~ `V4__job_created_at_index.sql`)이 만들고, JPA는 `ddl-auto: validate`로 검증만 한다.

---

## 핵심 설계 결정

| 결정 | 채택한 방식 | 대안과 안 고른 이유 |
|---|---|---|
| 상태 전이 | `ContentStatus`의 `EnumMap` 전이표(`canTransitionTo`) 한 곳에서만. 7×7 전이 49조합 전수 테스트(`ContentStatusTest`) | 서비스 곳곳의 `if (status == …)`는 새 상태·전이를 빠뜨리기 쉽다. Spring Statemachine은 이벤트·가드·영속화가 필요할 때 쓸 도구라, 상태 7개·부수 동작 없는 지금은 표 하나가 가장 읽기 쉽고 테스트하기 쉽다 |
| 스키마 관리 | Flyway 마이그레이션 + `ddl-auto: validate`. 이미 적용된 V1은 고치지 않고 V2~V4로 이어 쓴다(체크섬) | `ddl-auto: update`는 적용 이력이 코드에 남지 않고 엔티티 변경이 조용히 스키마를 바꿔 환경마다 드리프트가 생긴다. `validate`는 기동 시 엔티티와 실제 스키마 불일치를 바로 잡는다 |
| `next_retry_at` NOT NULL | V2에서 DB `DEFAULT now()` + `NOT NULL` | 앱이 INSERT 때 `now()`를 넣기로만 하면 한 곳이라도 빠지는 순간 `NULL <= now()`가 참이 아니라 job이 영원히 안 집히는 무음 실패가 된다. 쿼리를 `COALESCE(next_retry_at, created_at) <= now()`로 바꾸는 방법은 `(status, next_retry_at)` 인덱스를 쓰지 못해 탈락 |
| 멱등 키 범위 | V2에서 `UNIQUE (content_id, idempotency_key)` | 테이블 전역 `UNIQUE (idempotency_key)`는 다른 콘텐츠가 같은 키를 보내면 남의 `jobId`를 돌려주고 정상 요청을 막는다(트러블슈팅 #3). 생성 요청은 소유자만 하므로 콘텐츠 범위 = 요청자 범위 |
| 중복 생성 2중 방어 | ① `Idempotency-Key` 헤더 필수(없으면 400) → ② Redis `SET lock:content:{id}:generate {uuid} NX PX 10000`(실패 409) → ③ `generation_job` INSERT(유니크 위반이면 기존 job 200 + 같은 jobId) → 202 → `finally`에서 Lua 값 비교 삭제 | 락은 빠른 차단(불필요한 INSERT·LLM 비용 방지)이지만 TTL 만료로 뚫릴 수 있고, 유니크는 영구 보장이다. **락=성능 장치, 유니크=정합성 장치**로 역할을 나눴다 |
| 인증·토큰 회전 | Spring Security 6 stateless + 구글 OAuth2, JWT access 30분 / refresh 7일. refresh는 Redis `refresh:{memberId}`에 `jti`만 저장하고 재발급마다 Lua로 원자 회전, 이미 쓴 refresh 재사용은 401, 로그아웃 시 삭제 | refresh를 DB에 두면 회전·만료·삭제를 직접 관리해야 한다. Redis TTL과 Lua 원자 연산이 이 용도에 맞다. JWT는 외부 라이브러리 없이 Spring 내장 Nimbus(`oauth2-resource-server`)를 쓴다 |
| 권한·감사 | RBAC 3역할을 위계 없이 분리 + 소유권 확인. 403도 `AccessDeniedAuditor`로 `audit_log`에 기록 | `ADMIN ⊃ REVIEWER ⊃ CREATOR` 위계를 두면 검수자가 자기 글을 승인하는 셀프 승인이 열린다. 감사 로그를 지우거나 고치는 API는 없다 |
| 비동기 작업 큐 | PostgreSQL `generation_job` + 워커 폴링(3초, 배치 10). `FOR UPDATE SKIP LOCKED`로 클레임 → 짧은 트랜잭션으로 `RUNNING` → **트랜잭션 밖에서** LLM 호출 → 새 트랜잭션으로 결과 저장 | 초기 규모에서 Kafka 운영 부담이 더 크다. `SKIP LOCKED`면 워커가 늘어도 같은 job을 두 번 집지 않는다. 규모가 커지면 SQS/Kafka로 이행한다 |
| 죽은 워커의 job 회수 | `RUNNING` 동안 `next_retry_at`을 리스 만료 시각(기본 600초)으로 재사용. 만료된 `RUNNING`을 다른 워커가 회수(`LEASE_EXPIRED`, 실패 1회) 후 `RETRYING`/`FAILED`. `ClaimedJob.attempts`와 DB `attempts`가 같고 `RUNNING`일 때만 complete/fail 반영(펜싱) | 새 `started_at` 컬럼(V5)+인덱스 대신 기존 컬럼과 `(status, next_retry_at)` 인덱스를 그대로 쓴다. 펜싱이 없으면 늦게 돌아온 워커가 이미 회수된 job의 결과를 덮어쓴다 |
| 재시도·비용 | `attempts < max_attempts(3)`이면 `RETRYING`, `next_retry_at = now + 2^attempts`초(2초, 4초). 3회 후 `FAILED`, 재시도 불가 오류는 즉시 `FAILED`. 토큰·비용(`numeric(12,6)`)·지연을 job에 기록 | — 단가 `app.llm.price.*` 기본값은 0이다. 확인 전까지 가격을 지어내지 않도록 토큰 수만 정상 기록한다 |
| 자산 업로드 | MinIO **presigned PUT URL** (10분 만료, 최대 10MB, png/jpeg/webp/pdf). `Content-Type`·`Content-Length`를 서명에 포함해 크기·형식 위조는 403. 서버는 파일 바이트를 중계하지 않고 `asset` 메타데이터만 DB에 남긴다 | 서버가 파일을 받아 S3로 넘기면 트래픽·메모리가 서버를 거친다. MinIO 전용 클라이언트 대신 AWS SDK v2 `s3`(path-style)를 써서 `endpoint`만 바꾸면 실제 S3로 옮길 수 있다 |
| 상세 캐시 | Redis `contentDetail::{id}`, TTL 60초, `transactionAware`로 커밋 후 evict | 상세 조회는 가장 빈번한 읽기 경로다. `transactionAware`를 붙이면 트랜잭션이 롤백됐을 때 캐시가 먼저 지워지는 일이 없다 |
| health 프로브 | liveness는 앱 자신만, readiness는 `db`·`redis` 포함. `show-details: when-authorized` | DB가 잠깐 끊겼다고 liveness가 실패하면 모든 파드가 동시에 재시작된다. 비로그인 응답은 `{"status":"UP"}`만 노출한다 |
| 배포 단위 | 같은 이미지, 다른 프로파일(`api`/`worker`) | 마이크로서비스로 쪼개는 것은 이 규모에서 범위 밖. 하나의 코드베이스와 이미지로 배포만 나눈다 |

---

## 트러블슈팅 요약

| # | 증상 | 원인 → 해결 | 확인 |
|---|---|---|---|
| [#1](docs/troubleshooting.md) | `minio/minio`·`quay.io/minio/minio` 이미지 pull 실패(미존재·401) | 공식 저장소 익명 접근 불가 → 커뮤니티 포크 `pgsty/minio:RELEASE.2026-08-04T00-00-00Z`로 교체. command·env·포트는 그대로 | MinIO health 200, 실제 presigned 업로드 테스트 통과(89개, skipped 0) |
| [#2](docs/troubleshooting.md) | `next_retry_at`이 NULL인 QUEUED job이 영원히 안 집힘 | V1 컬럼이 NULL 허용·기본값 없음 → `NULL <= now()`는 참이 아님. V2에서 `DEFAULT now()` + `NOT NULL` | `GenerationJobSchemaTest` |
| [#3](docs/troubleshooting.md) | 다른 콘텐츠가 같은 `Idempotency-Key`를 보내면 유니크 위반 | 테이블 전역 unique → 남의 `jobId`를 돌려주는 위험. V2에서 `(content_id, idempotency_key)` 복합 unique로 좁힘 | `GenerationJobSchemaTest` (같은 콘텐츠+같은 키 위반, 다른 콘텐츠+같은 키 각각 생성) |
| [#4](docs/troubleshooting.md) | Windows 체크아웃의 `gradlew`가 CRLF라 컨테이너 빌드가 exit 127 | `.gitattributes`에 `gradlew text eol=lf`를 넣어 저장소 규칙으로 고정 | `docker build` 성공, CI(ubuntu) 통과 |
| [#5](docs/troubleshooting.md) | kind 첫 배포에서 api·worker 파드가 각 2회 재시작 | postgres보다 먼저 떠서 Flyway 연결 실패 → K8s가 재시작하며 수렴. `depends_on`이 없는 K8s에서는 표준 동작이라 유지 | 파드 6개 Running, Ingress `/actuator/health` 200 |

전문과 "왜 이 방법인가"는 [docs/troubleshooting.md](docs/troubleshooting.md)에 있다.

---

## 구현 현황 (Day 1~6)

| Day | 내용 | 누적 테스트 |
|---|---|---|
| **Day 1** 뼈대 | Gradle·Spring Boot 3.5.16·Java 17, docker compose(postgres·redis·minio), Flyway V1(6 테이블·인덱스 4개), `ContentStatus` 7상태 전이표 | 20 통과 |
| **Day 2** 회원·인증 | `Member`, JWT(access 30분 / refresh 7일, Redis `jti` 원자 회전), stateless Security, 구글 OAuth2(키 없으면 비활성), 에러 규약 `{code, message, traceId}`, V3 | 37 통과 |
| **Day 3** 콘텐츠·캐시·멱등 | `Content` CRUD, `@Version` 낙관적 락, 상세 Redis 캐시 60초, 생성 요청 `202` + `Idempotency-Key` + Redis 락, `GET /api/jobs/{id}`, `AuditLogger` | 64 통과 |
| **Day 4** 워커·LLM·재시도·비용 | `JobPoller`(`@Profile("worker")`, 3초·배치 10), `JobTransactions` claim/complete/fail, `LlmClient`(Fake/Gemini), 지수 백오프 재시도, `CostCalculator` | 76 통과 |
| **Day 5** 검수·발행·감사·자산 | 승인·반려(`REVIEWER`), 발행(`ADMIN`), 발행 실패 `REQUIRES_NEW` 기록, 403 감사, 비용 집계 API + V4, MinIO presigned PUT(실제 업로드 검증) | 85 → 89 통과 |
| **Day 6** CI·Docker·K8s | multi-stage `Dockerfile`(169MB 압축, UID 10001), `.gitattributes`, compose `app`·`worker`(`profiles: [app]`), GitHub Actions(`test`·`docker`), `k8s/` 매니페스트, kind 6파드 Running | **92 통과 · 0 skipped · 0 failed** |

- 2026-12-19: MinIO 이미지 교체 후 `./gradlew test --rerun-tasks` 89개 통과, skipped 0
- 2026-12-21: 죽은 워커 회수(리스) + `attempts` 펜싱 보강, 92개 통과 — `docs/작업노트.md`
- 2026-12-21: GitHub Actions run `50821274427` — test ✓ · docker ✓
- kind 클러스터 `contentops`(kind v0.33.0, k8s v1.37.0): 파드 6개 Running(api 2 · worker 1 · postgres · redis · minio), `http://localhost/actuator/health` 200, `/api/me` 401

### 아직 안 한 것 (Day 7 예정)

- **부하·동시성 검증과 수치**: 100스레드 동시성 테스트(같은 키 100건 → job 1건, 다른 키 100건 → 워커 2대 중복 0건)와 측정값 기록은 **아직 안 했다. 수치를 지어내지 않는다.**
- **문서**: ADR `0001~0003`, OpenAPI(springdoc) 또는 `docs/api.md`
- **관리자 데모 UI**: 없음. API로만 동작한다.
- **외부 공개 배포 URL**: 없음. 로컬 kind 클러스터 검증까지만 했다.
- **실제 구글 로그인 왕복**: 클라이언트 키가 없어 미검증. 키를 넣으면 켜진다.
- **실제 Gemini 호출**: 키가 없어 미검증. 기본은 `FakeLlmClient`이고 단가(`app.llm.price.*`)는 TODO·0이다.
- **업로드 완료 확인 단계**: presign 시점에 `asset` 행을 저장하며, 업로드 완료 여부를 확인하는 콜백·HEAD는 없다.
- **kind 내부 생성→워커 처리 왕복**: 토큰 발급 경로가 구글 로그인뿐이라 클러스터 안에서는 생략했다. Day 7에서 로컬로 함께 측정한다.

---

## API

에러 응답은 항상 `{"code":"…","message":"…","traceId":"…"}`이다.

| Method | Path | 권한 | 설명 |
|---|---|---|---|
| GET | `/oauth2/authorization/google` | 공개 | 구글 로그인 시작 |
| POST | `/api/auth/refresh` | 공개 | refresh로 access 재발급(Redis 검증·회전) |
| POST | `/api/auth/logout` | 로그인 | Redis refresh 삭제 |
| GET | `/api/me` | 로그인 | 내 정보·역할 |
| POST | `/api/contents` | CREATOR | 초안 생성 |
| GET | `/api/contents?status=&page=&size=` | 로그인 | 목록(페이징·상태 필터) |
| GET | `/api/contents/{id}` | 로그인 | 상세(Redis 캐시 60초) |
| PATCH | `/api/contents/{id}` | CREATOR(본인) | 제목·본문 수정(`version` 필수) |
| POST | `/api/contents/{id}/generate` | CREATOR(본인) | 생성 요청. `Idempotency-Key` 필수 → `202` |
| GET | `/api/jobs/{id}` | 로그인 | job 상태·토큰·비용·지연 |
| POST | `/api/contents/{id}/review` | REVIEWER | `{"action":"APPROVE","comment":"…"}` 또는 `REJECT` (반려 시 comment 필수) |
| POST | `/api/contents/{id}/publish` | ADMIN | 발행 |
| POST | `/api/contents/{id}/assets/presigned-url` | CREATOR(본인) | 업로드 presigned PUT URL 발급 |
| GET | `/api/admin/metrics/costs?from=&to=` | ADMIN | 일별 토큰·비용·평균 지연·실패율(Asia/Seoul, 최대 92일) |

주요 에러 코드: `400 VALIDATION_FAILED` / `IDEMPOTENCY_KEY_REQUIRED` / `INVALID_STATUS_TRANSITION` / `REJECT_REASON_REQUIRED`, `401 UNAUTHORIZED`, `403 FORBIDDEN`, `404 NOT_FOUND`, `409 GENERATION_IN_PROGRESS` / `DUPLICATE_REQUEST` / `CONCURRENT_MODIFICATION`, `500 INTERNAL_ERROR`

---

## 로컬 실행

준비물: JDK 17, Docker Desktop(또는 docker + compose 플러그인)

### 1) 인프라 + 앱

```bash
docker compose up -d                          # postgres · redis · minio
./gradlew bootRun                             # 기본 프로파일 local,api · :8080
curl http://localhost:8080/actuator/health    # {"status":"UP"}
```

compose의 `app`(api `:8080`)·`worker`(`:8081`)는 `profiles: [app]`이라 기본 `up -d`에서는 뜨지 않는다(로컬 `bootRun`·테스트와 포트가 겹치지 않게). 컨테이너로 함께 띄우려면:

```bash
docker compose --profile app up -d --build
```

| 서비스 | 이미지 | 포트 | 로컬 계정 |
|---|---|---|---|
| `postgres` | `postgres:16-alpine` | 5432 | DB/USER/PW `contentops` |
| `redis` | `redis:7-alpine` (appendonly) | 6379 | — |
| `minio` | `pgsty/minio:RELEASE.2026-08-04T00-00-00Z` | 9000(S3 API) · 9001(콘솔) | `contentops` / `contentops123` |

### 2) 테스트

```bash
./gradlew test --rerun-tasks    # 92개 통과, skipped 0
```

통합 테스트는 `localhost:5432/6379/9000`에 붙으므로 `docker compose up -d` 상태여야 한다(Testcontainers 미사용). MinIO가 없으면 실제 presigned 업로드 테스트는 skipped가 된다. `--rerun-tasks` 없이 실행하면 UP-TO-DATE로 이전 결과가 재사용될 수 있다.

### 3) 구글 로그인 (선택)

```bash
cp .env.example .env    # GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET 채우기 (.env는 커밋되지 않는다)
./gradlew bootRun
# 브라우저에서 http://localhost:8080/oauth2/authorization/google
```

- 구글 클라우드 콘솔 OAuth 클라이언트(웹 애플리케이션)의 승인된 리디렉션 URI: `http://localhost:8080/login/oauth2/code/google`
- 키가 없으면 **구글 로그인만 꺼지고** 앱은 정상 기동한다(로그에 `구글 OAuth2 로그인 비활성`).
- 역할 변경 API는 없다. DB에서 직접 바꾼다:

```bash
docker compose exec postgres psql -U contentops -d contentops \
  -c "update member set role='ADMIN' where email='you@gmail.com'"
```

### 4) JWT secret

- 프로파일을 지정하지 않으면 `local`로 뜨고 로컬 전용 더미 secret을 쓴다.
- 그 외 프로파일(`prod` 등)은 `JWT_SECRET`(32바이트 이상)이 없거나 더미값이면 **기동이 실패**한다(`JwtSecretPolicy`).

### 5) Docker 이미지 · kind 배포

```bash
docker build -t content-ops:local .

kind create cluster --name contentops --config k8s/dev/kind-config.yaml
# kind 공식 ingress-nginx 매니페스트: https://kind.sigs.k8s.io/docs/user/ingress/#ingress-nginx
kubectl apply -f https://raw.githubusercontent.com/kubernetes/ingress-nginx/main/deploy/static/provider/kind/deploy.yaml

kind load docker-image content-ops:local --name contentops
kubectl apply -f k8s/00-namespace.yaml -f k8s/configmap.yaml
kubectl -n contentops create secret generic contentops-secret \
  --from-literal=JWT_SECRET="$(openssl rand -base64 48)" \
  --from-literal=DB_PASSWORD=contentops \
  --from-literal=MINIO_ACCESS_KEY=contentops \
  --from-literal=MINIO_SECRET_KEY=contentops123
kubectl apply -f k8s/dev/infra.yaml -f k8s/service.yaml \
  -f k8s/deployment-api.yaml -f k8s/deployment-worker.yaml -f k8s/ingress.yaml

kubectl -n contentops get pods      # api 2 · worker 1 · postgres · redis · minio (총 6)
curl http://localhost/actuator/health
```

- `k8s/dev/infra.yaml`은 kind 검증 전용(emptyDir)이다. 운영이라면 관리형 DB·Redis·S3를 쓰고 이 파일은 적용하지 않는다.
- 비밀값은 `k8s/secret.sample.yaml`을 참고해 `kubectl create secret`으로 만든다. 값이 빈 샘플을 그대로 apply하면 `prod` 프로파일이 기동을 거부한다(의도된 동작).
- 처음 기동할 때 앱 파드가 postgres보다 먼저 떠서 Flyway 연결 실패로 재시작될 수 있다(트러블슈팅 #5). K8s가 재시작하며 수렴한다.

### 주요 환경변수

| 변수 | 기본값 | 설명 |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `local,api` | `prod,api` / `local,worker` / `prod,worker` |
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | `jdbc:postgresql://localhost:5432/contentops` / `contentops` / `contentops` | PostgreSQL |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` | Redis |
| `JWT_SECRET` | local 전용 더미 | 32바이트 이상. `local` 외 프로파일에서는 필수 |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | 없음(비활성) | 구글 OAuth2 |
| `MINIO_ENDPOINT` / `MINIO_ACCESS_KEY` / `MINIO_SECRET_KEY` | `http://localhost:9000` / local 더미 | 자산 저장소 |
| `LLM_PROVIDER` / `LLM_MODEL` / `GEMINI_API_KEY` | `fake` / 없음 | `gemini`일 때 키·모델 필수 |
| `LLM_PRICE_INPUT_PER_MTOK` / `LLM_PRICE_OUTPUT_PER_MTOK` | `0` | 100만 토큰당 USD. 확인 전 TODO |

---

## 상세 문서

- [docs/작업노트.md](docs/작업노트.md) — Day 1~6 구현·검증 기록, 그날 확인한 것과 못 한 것
- [docs/troubleshooting.md](docs/troubleshooting.md) — 트러블슈팅 #1~#5 (증상 → 원인 → 해결 → 왜 이 방법인가 → 검증)

## 하지 않은 것

- 프론트엔드·관리자 웹 UI (HTTP API만 있다)
- Swagger UI·OpenAPI 문서 (Day 7 예정)
- 부하테스트·동시성 검증 수치 (Day 7 예정 — 아직 측정하지 않았다)
- 외부 공개 배포 URL·운영 배포 자동화(ArgoCD) — kind 로컬 검증까지만
- 실제 영상 생성(T2V·I2V), 결제, 알림(메일·푸시), 검색엔진
- Kafka/RabbitMQ, 마이크로서비스 분할
- Prometheus·Grafana 모니터링 스택 (actuator health·info 노출까지만)
- 멀티테넌시, 국제화, 실제 S3·CloudFront
- 실제 구글 로그인 왕복·실제 Gemini 호출 (키 없음)
