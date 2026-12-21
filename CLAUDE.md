# CLAUDE.md — ContentOps 작업 지침

이 파일은 Claude Code가 이 저장소(`content-ops`)에서 작업할 때 자동으로 읽는 마스터 지침이다.
아래 규칙은 "코드를 빨리 많이 만드는 것"이 아니라 **면접에서 내가 직접 설명하고 방어할 수 있는 코드**를 남기는 데 목적이 있다. 모든 작업은 이 기준으로 판단한다.

- 프로젝트: ContentOps — AI 콘텐츠 검수·발행 백오피스
- 저장소: https://github.com/suhyeon-ju/content-ops (public, `main`)
- 최종 수정: 2026-12-16

---

## 0. 30초 요약 (이것만 어겨도 작업 실패로 본다)

1. **한 번에 한 Day, 한 기능 단위로만 구현한다.** 범위 밖 기능은 만들지 않고, 필요해 보이면 "다음 Day 제안"으로만 남긴다.
2. **테스트를 실제로 실행해 통과를 확인하기 전에는 "완료"라고 말하지 않는다.** 못 돌렸으면 못 돌렸다고 쓴다.
3. **비밀값(키·비밀번호·토큰)을 코드·설정·커밋에 넣지 않는다.** 전부 환경변수로만 받는다.
4. 작업을 마치면 매번 ① 설계 이유 ② 면접 꼬리질문 1개와 답 ③ 내가 직접 확인할 명령 1~2줄을 쉬운 한국어로 붙인다(11장 형식).

---

## 1. 프로젝트 목적과 정체성

- **무엇**: 콘텐츠를 LLM으로 생성하고(GENERATING) → 사람이 검수하고(HITL) → 발행(PUBLISHED)하는 사내 백오피스 API.
- **왜 만드는가**: 단순 CRUD 포트폴리오가 아니다. 백엔드 4년 8개월 경력 뒤 비개발 직무로 1년 3개월을 보낸 지원자가, 최근 실무 스택(Spring Boot 3 / JPA / Redis / Docker / Kubernetes / CI)과 **동시성·비동기·인증·운영 관점**을 실제로 다뤘다는 증거물이다.
- **면접에서 이 프로젝트로 답할 질문 3개** (모든 설계는 이 3개에 답하기 위해 존재한다):
  1. 중복 요청과 중복 실행을 어떻게 막았나 → 5장 ②, ③
  2. 외부 LLM 호출의 지연·실패·비용을 어떻게 다뤘나 → 5장 ③
  3. 상태가 있는 도메인에서 잘못된 전이와 권한 위반을 어떻게 막았나 → 5장 ①, ④
- **정직 원칙**: 이력서·README·면접 답변에는 **실제로 구현하고 실행해서 확인한 것만** 쓴다. "운영했다", "프로덕션 트래픽" 같은 표현은 쓰지 않는다. 검증 중이면 "작성·검증 중"이라고 쓴다.

---

## 2. 확정 기술 스택과 실행 환경 (바꾸지 않는다)

| 영역 | 확정 사항 | 이유 |
|---|---|---|
| 언어/런타임 | **Java 17** (Gradle toolchain) | CJ올리브 공고의 "Java 17+" 문구와 일치 |
| 프레임워크 | **Spring Boot 3.5.16**, Spring MVC, Spring Data JPA, Spring Security 6 | Boot 3 = Jakarta·Security 6 경험 |
| 빌드 | **Gradle** (wrapper 8.14), Groovy DSL | 저장소에 이미 구성됨 |
| DB | **PostgreSQL 16** + **Flyway**, `ddl-auto: validate` | 스키마 이력이 남아야 배포 재현성이 생긴다 |
| 캐시/락/토큰 | **Redis 7** | 캐시·분산 락·refresh 토큰 세 용도 |
| 파일 저장 | **MinIO** (S3 호환, presigned URL) | S3 API 그대로 쓰면서 비용 0 |
| 컨테이너 | Docker, docker compose, **multi-stage Dockerfile** | 이미지 크기·재현성 |
| 오케스트레이션 | **kind** (로컬 Kubernetes) | 매니페스트를 실제로 apply해서 검증 |
| CI | **GitHub Actions** | 무료·즉시 시작 |
| LLM | Gemini API (무료 티어), 인터페이스 뒤로 격리 | 키 없이도 테스트가 돌아야 한다 |

**의존성 추가 규칙**: 위 목록에 없는 라이브러리(예: MapStruct, QueryDSL, Kafka, Testcontainers)는 추가하지 않는다. 꼭 필요해 보이면 코드를 쓰기 전에 사용자에게 이유·대안·비용을 한 줄로 제시하고 승인을 받는다.

**로컬 실행 (기본 3줄)**
```bash
docker compose up -d
./gradlew bootRun
curl http://localhost:8080/actuator/health   # {"status":"UP"}
```

**compose 서비스 사실 (이미 저장소에 있음, 이름·포트·계정을 바꾸지 않는다)**

| 서비스 | 이미지 | 접속 |
|---|---|---|
| `postgres` | postgres:16-alpine | `localhost:5432`, DB/USER/PW 모두 `contentops` |
| `redis` | redis:7-alpine | `localhost:6379`, appendonly |
| `minio` | pgsty/minio (포크) | S3 API `localhost:9000`, 콘솔 `localhost:9001`, 계정 `contentops` / `contentops123` |

---

## 3. 현재 저장소 상태 (2026-12-21 기준 — Day 6 완료, 다음은 Day 7)

이미 있는 것. **다시 만들지 말고 이어서 쓴다.** 세션별 상세 기록은 `docs/작업노트.md`, 겪은 문제는 `docs/troubleshooting.md`가 근거다.

| 파일 | 내용 |
|---|---|
| `build.gradle` | Day 1 의존성 + Spring Security 계열(`security`, `oauth2-client`, `oauth2-resource-server`, `spring-security-test`). 외부 JWT 라이브러리 없음 |
| `docker-compose.yml` | postgres·redis·minio(`pgsty/minio` 포크, troubleshooting #1) + named volume 3개 + healthcheck |
| `application.yml` | DB·Redis 환경변수, `ddl-auto: validate`, `open-in-view: false`, health `show-details: when-authorized`, `app.jwt.*`, `.env` optional import, `local` 기본 프로파일 |
| `db/migration/V1__init.sql` | 6 테이블 + 인덱스 4개 |
| `db/migration/V2__fix_generation_job_claim_and_idempotency.sql` | `next_retry_at` NOT NULL default now(), 멱등 키 유니크를 `(content_id, idempotency_key)`로 |
| `db/migration/V3__member_provider_unique.sql` | `member (provider, provider_id)` 유니크 |
| `common/error/*`, `common/web/TraceIdFilter` | `ErrorCode`·`BusinessException`·`ErrorResponse{code,message,traceId}`·`GlobalExceptionHandler`, traceId MDC |
| `auth/**` | `Member`·`MemberRole`, JWT(access 30m / refresh 7d, Redis `refresh:{memberId}`에 jti 저장·Lua 원자 회전), `SecurityConfig`(stateless, 401·403 JSON), 구글 OAuth2(키 없으면 비활성), `/api/auth/refresh`·`/api/auth/logout`·`/api/me` |
| `content/domain/ContentStatus.java` | 7개 상태 + 허용 전이표 |
| `content/**` (Day 3) | `Content`(`changeStatus`, `@Version`, DRAFT·REJECTED만 수정), CRUD API, 상세 Redis 캐시(`ContentCacheConfig`, transactionAware) |
| `job/**` (Day 3) | `GenerationJob`·`JobStatus`, `GenerationLock`(NX PX + Lua 비교 삭제), `GenerationRequestService`/`GenerationJobWriter`(멱등), `GET /api/jobs/{id}` |
| `common/audit/*` (Day 3) | `AuditLogger`(MANDATORY 전파) — 현재는 상태 전이만 기록 |
| `job/llm/*`, `job/worker/*` (Day 4) | `LlmClient`(Fake 기본/Gemini), `CostCalculator`, `JobTransactions`(claim SKIP LOCKED / complete / fail), `JobProcessor.pollOnce`, `JobPoller`(`@Profile("worker")`) |
| 프로파일 (Day 4) | 기본 `local,api`. 컨트롤러 `@Profile("api")`. `application-api.yml`, `application-worker.yml`(8081, health만) |
| `review/**`, `metrics/**` (Day 5) | 승인·반려(`ReviewService`, review 이력), 발행(`published_at`), 일별 비용 집계(Asia/Seoul) + V4 `idx_job_created_at` |
| `common/audit/*` (Day 5) | 승인·반려·발행·발행 실패(REQUIRES_NEW)·403(`AccessDeniedAuditor`) 기록, `AuditLogReader` |
| `content/asset/*` (Day 5) | AWS SDK v2 `s3` 2.61.1(사용자 승인), presigned PUT(타입·크기 서명), api 프로파일 전용 |
| 보강 (12-21) | 죽은 워커 job 회수: RUNNING 의 `next_retry_at`=리스 만료, `expireLease`(LEASE_EXPIRED), `ClaimedJob.attempts` 펜싱 |
| Day 6 (완료) | `Dockerfile`(multi-stage, UID 10001), `.gitattributes`(gradlew LF), compose `app`·`worker`(`profiles: [app]`), `.github/workflows/ci.yml`, `k8s/`(+`k8s/dev/` kind 전용 인프라) |
| 테스트 | **92개 전부 통과 · skipped 0 · 실패 0** (2026-12-21) |

**검증 상태 (사실)**
- Day 1: postgres·redis로 Flyway 적용, `/actuator/health` 200 확인.
- Day 2: `./gradlew test` 37개 통과, curl로 `/api/me` 401 JSON, prod 프로파일 JWT_SECRET 미설정 시 기동 실패 확인.
- 미확인: 실제 구글 로그인 왕복(클라이언트 키 없음), 실제 Gemini 호출(키 없음). `app.llm.price.*`는 0(TODO, 단가 확인 필요).
- **MinIO**: 공식 이미지 pull 실패로 `pgsty/minio:RELEASE.2026-08-04T00-00-00Z`(커뮤니티 포크)로 교체. presigned PUT 실제 업로드 200, 크기 위조 403 확인(2026-12-19).
- Day 6: 이미지 169MB(압축). kind(v0.33.0)에 apply → 파드 6개 Running, Ingress `/actuator/health` 200. Actions test·docker 성공(2026-12-21).
- 성공 응답은 래퍼(`ApiResponse`) 없이 DTO 그대로, 에러만 `ErrorResponse`로 감싼다(Day 2 결정).

**패키지 구조 (예정, 이 이름을 쓴다)**
```
com.contentops
├─ common/     공통 응답·에러 규약, 예외, AOP(감사 로그), 설정 프로퍼티
├─ auth/       member 엔티티·리포지토리, JWT, Security 설정, OAuth2, RBAC
├─ content/    콘텐츠 도메인·서비스·컨트롤러, 상태 전이, 캐시
├─ job/        generation_job, 워커 폴러, LlmClient(가짜/실제), 재시도·비용 계측
├─ review/     검수(승인/반려), 발행
└─ metrics/    비용·지연 집계 API
```

---

## 4. 아키텍처와 프로파일 분리

```
[Swagger/curl]
     │
[Ingress(nginx, kind)] → [Service] → [Deployment: api, replicas 2] ─┬→ PostgreSQL (Flyway)
                                     [Deployment: worker, replicas 1~2] ┴→ Redis (캐시·락·refresh)
                                                                        └→ Gemini API / MinIO(S3)
```

- **같은 이미지, 다른 프로파일**로 api와 worker를 배포한다. 서비스를 둘로 쪼개지 않는다.
- `api` 프로파일: 웹 요청(콘텐츠·검수·승인·발행·집계). 컨트롤러와 스케줄러에 `@Profile("api")`.
- `worker` 프로파일: job 폴링·LLM 호출·재시도. 폴러 빈에 `@Profile("worker")`.
- 두 프로파일 모두 actuator health는 살려 둔다(K8s probe용). worker는 엔드포인트 노출을 health로만 제한한다.
- **외부 의존은 인터페이스 뒤로 격리한다.** LLM은 `LlmClient` 인터페이스 + `FakeLlmClient`(기본·테스트) / `GeminiLlmClient`(`app.llm.provider=gemini`). 저장소도 `AssetStorage` 인터페이스 + MinIO 구현.
  → 이유: 키가 없어도 테스트·CI가 돌고, 면접에서 "외부 의존을 어떻게 테스트하나"에 답이 된다.

---

## 5. 절대 지켜야 할 설계 4원칙

### ① 상태 머신 — 전이는 한 곳에서만

- `ContentStatus`(DRAFT → GENERATING → REVIEW_REQUESTED → APPROVED → PUBLISHED / GENERATING → FAILED / REVIEW_REQUESTED → REJECTED → GENERATING)가 유일한 근거다.
- 서비스·컨트롤러에 `if (status == "APPROVED")` 같은 문자열/분기 하드코딩 금지. 전이는 `Content.changeStatus(ContentStatus next)` 도메인 메서드 한 곳에서만 일어나고, 위반 시 `InvalidStatusTransitionException` → **400 + `INVALID_STATUS_TRANSITION`**.
- 상태를 바꾸는 모든 경로는 한 트랜잭션 안에서 ① 상태 변경 ② `review` 또는 `audit_log` 기록을 함께 남긴다.
- 재시도 중에도 콘텐츠는 `GENERATING`을 유지한다. 재시도 여부·횟수는 `generation_job`이 갖는다(책임 분리).

### ② 중복 생성 요청의 2중 방어

요청 순서를 고정한다.

```
1. 헤더 Idempotency-Key 확인 → 없으면 400 IDEMPOTENCY_KEY_REQUIRED
2. Redis 락: SET lock:content:{contentId}:generate {uuid} NX PX 10000
   → 실패하면 409 GENERATION_IN_PROGRESS (다른 요청이 진행 중)
3. generation_job INSERT (idempotency_key UNIQUE)
   → 유니크 위반이면 기존 job을 찾아 200 + 같은 jobId (같은 요청 = 같은 결과)
4. 202 Accepted + jobId
5. finally: 락 해제. 값이 내 uuid와 같을 때만 지운다(compare-and-delete, Lua).
```

- **왜 둘 다인가**: 락은 빠른 차단(불필요한 INSERT·LLM 비용 방지)이지만 TTL 만료·시계 오차로 뚫린다. 유니크는 영구 보장이다. **락=성능 장치, 유니크=정합성 장치**로 역할을 나눴다.
- 락 해제를 `finally`에 두고 TTL을 최종 안전장치로 둔 이유도 같은 맥락이다. 남의 락을 지우지 않도록 값 비교를 반드시 넣는다.

### ③ 비동기 작업 큐 — 워커가 중복 처리하지 않는 클레임

```sql
-- PostgreSQL. 워커 2대가 동시에 돌아도 같은 job을 두 번 집지 않는다.
SELECT id FROM generation_job
WHERE status IN ('QUEUED', 'RETRYING') AND next_retry_at <= now()
ORDER BY next_retry_at
LIMIT 10
FOR UPDATE SKIP LOCKED;
```

- 폴링 주기 3초, 배치 10건(`app.worker.*`). 브로커(Kafka) 없이 시작한 이유: 초기 규모에서 운영 부담이 더 크고, 이 방식으로도 분당 수천 건은 충분하다. 규모가 커지면 SQS/Kafka로 이행한다는 판단을 ADR에 남긴다.
- **트랜잭션 경계**: ①짧은 트랜잭션으로 job을 `RUNNING`으로 클레임 → ②**트랜잭션 밖에서** LLM 호출(외부 HTTP를 DB 트랜잭션 안에 넣지 않는다) → ③새 트랜잭션으로 결과·토큰·비용·지연 저장.
- **재시도**: 실패 시 `attempts+1`. `attempts < max_attempts(3)`이면 `RETRYING`, `next_retry_at = now + 2^attempts초`. 3회를 다 쓰면 `FAILED` + `error_code`, 콘텐츠도 `FAILED`.
- **계측**: 성공 시 `prompt_tokens`, `completion_tokens`, `cost_usd`, `latency_ms`를 남긴다. 단가는 `application.yml`(`app.llm.price.*`)에서 읽는다. **가격을 기억으로 지어내지 않는다** — 확인 안 됐으면 TODO 주석과 함께 사용자에게 확인 요청.

### ④ 인증·인가·감사

- Spring Security 6 + **구글 OAuth2 로그인** + **JWT**(access 30분 / refresh 7일, refresh는 Redis `refresh:{memberId}`에 저장·회전).
- RBAC 3역할: `CREATOR`(초안 생성·수정·생성 요청·자산 업로드) / `REVIEWER`(승인·반려) / `ADMIN`(발행·비용 집계·전체 조회).
- 권한은 두 겹으로 본다: ① 엔드포인트 역할(`@PreAuthorize` 또는 Security 설정) ② **소유권 확인**(CREATOR는 자기 콘텐츠만 수정·생성 요청).
- `audit_log`에 남기는 것: 상태 전이, 승인/반려, 발행, 권한 위반(403), 발행 실패. 필드 `actor_id, action, target_type, target_id, detail(jsonb), ip`.
- **감사 로그를 지우거나 수정하는 API는 만들지 않는다.**

---

## 6. API 계약

이 표가 계약이다. 경로·메서드·권한을 임의로 바꾸지 않는다.

| Day | Method | Path | 권한 | 설명 |
|---|---|---|---|---|
| 2 | GET | `/oauth2/authorization/google` | 공개 | 구글 로그인 시작 |
| 2 | POST | `/api/auth/refresh` | 공개 | refresh로 access 재발급(Redis 검증) |
| 2 | POST | `/api/auth/logout` | 로그인 | Redis refresh 삭제 |
| 2 | GET | `/api/me` | 로그인 | 내 정보(역할 확인용) |
| 3 | POST | `/api/contents` | CREATOR | 초안 생성 |
| 3 | GET | `/api/contents?status=&page=&size=` | 로그인 | 목록(페이징·상태 필터) |
| 3 | GET | `/api/contents/{id}` | 로그인 | 상세(Redis 캐시 60초) |
| 3 | PATCH | `/api/contents/{id}` | CREATOR(본인) | 제목·본문 수정 |
| 3 | POST | `/api/contents/{id}/generate` | CREATOR(본인) | 생성 요청. `Idempotency-Key` 필수 → 202 |
| 3 | GET | `/api/jobs/{id}` | 로그인 | job 상태·토큰·비용·지연 |
| 5 | POST | `/api/contents/{id}/review` | REVIEWER | `{"action":"APPROVE|REJECT","comment":"..."}` (반려 시 comment 필수) |
| 5 | POST | `/api/contents/{id}/publish` | ADMIN | 발행 |
| 5 | POST | `/api/contents/{id}/assets/presigned-url` | CREATOR(본인) | 업로드 URL 발급 |
| 5 | GET | `/api/admin/metrics/costs?from=&to=` | ADMIN | 일별 토큰·비용·평균 지연·실패율 |

역할 검사는 Day 2에서 **테스트 전용 컨트롤러**(`src/test/java`의 `@TestConfiguration`)로 검증한다. 운영 코드에 확인용 임시 엔드포인트를 남기지 않는다.

**공통 응답·에러 규약** (Day 2에서 만들고 이후 전부 이 규약을 쓴다)

```json
{ "code": "INVALID_STATUS_TRANSITION", "message": "PUBLISHED 상태에서는 GENERATING 으로 바꿀 수 없습니다.", "traceId": "b1c2..." }
```

| HTTP | code | 언제 |
|---|---|---|
| 400 | `VALIDATION_FAILED`, `IDEMPOTENCY_KEY_REQUIRED`, `INVALID_STATUS_TRANSITION`, `REJECT_REASON_REQUIRED` | 입력·규칙 위반 |
| 401 | `UNAUTHORIZED` | 토큰 없음·만료·위조 |
| 403 | `FORBIDDEN` | 역할 부족·남의 콘텐츠 |
| 404 | `NOT_FOUND` | 대상 없음 |
| 409 | `GENERATION_IN_PROGRESS`, `DUPLICATE_REQUEST`, `CONCURRENT_MODIFICATION` | 락·유니크·낙관적 락 충돌 |
| 500 | `INTERNAL_ERROR` | 그 외(스택트레이스는 응답에 넣지 않는다) |

---

## 7. 코드 규약

- **생성자 주입**(`@RequiredArgsConstructor`), 필드 주입 금지. DTO는 `record`, 엔티티는 `@Entity` + `protected` 기본 생성자, setter 남발 금지(의미 있는 도메인 메서드).
- **레이어**: `controller`(HTTP·검증) → `service`(트랜잭션·규칙) → `repository`(JPA) + `domain`(상태·규칙). 컨트롤러에 비즈니스 로직 금지, 엔티티를 응답으로 직접 반환 금지.
- **트랜잭션**: 쓰기는 `@Transactional`, 조회는 `@Transactional(readOnly = true)`. 외부 HTTP(LLM·S3 메타 호출)는 트랜잭션 안에 넣지 않는다.
- **예외**: 도메인 예외는 `common.error`의 `BusinessException(code, message)` 계열로 통일하고 `@RestControllerAdvice` 한 곳에서 HTTP로 변환한다. 서비스에서 `ResponseEntity`를 만들지 않는다.
- **로깅**: `log.info`에 개인정보·토큰·프롬프트 전문을 남기지 않는다. job 로그는 `jobId`, `attempts`, `latencyMs`, `costUsd` 같은 계측값 중심. traceId는 MDC로.
- **설정 키 규약** (이름을 지어내지 말고 이 표를 쓴다)

| 키 | 의미 |
|---|---|
| `app.jwt.secret` / `app.jwt.access-ttl`(30m) / `app.jwt.refresh-ttl`(7d) | JWT |
| `app.lock.generate-ttl-ms` (10000) | 생성 요청 분산 락 TTL |
| `app.cache.content-ttl-seconds` (60) | 콘텐츠 상세 캐시 |
| `app.worker.poll-interval-ms` (3000) / `app.worker.batch-size` (10) / `app.worker.lease-seconds` (600) | 워커 폴링·죽은 워커 회수 |
| `app.llm.provider` (`fake` 기본, `gemini`) / `app.llm.model` / `app.llm.price.*` | LLM |
| `app.storage.endpoint` / `app.storage.bucket` (`contentops-assets`) / `app.storage.presign-expiry-minutes` (10) | MinIO |

- **Flyway**: 이미 적용된 `V1__init.sql`은 절대 수정하지 않는다. 스키마 변경은 `V2__...sql`, `V3__...sql`로 이어 쓴다. `ddl-auto`를 `update`/`create`로 바꾸지 않는다.
- **주석**: "무엇"이 아니라 **"왜"**를 쓴다. 예: `// 락 TTL이 풀린 뒤 들어온 요청은 유니크 제약이 막는다 — 락은 성능용, 유니크는 정합성용.`
- **포맷**: 4 spaces, UTF-8, 파일 끝 개행. 코드·주석·커밋 메시지는 한국어 가능(식별자는 영어).

---

## 8. 테스트 규칙

- 프레임워크: JUnit 5 + AssertJ + Spring Boot Test. **테스트 이름은 한국어 `@DisplayName`**으로 의도를 쓴다.
- 단위 테스트(도메인·상태 전이·재시도 계산): DB 없이 돈다.
- 통합 테스트(`@SpringBootTest`): `docker compose up -d` 상태에서 돈다. Testcontainers는 쓰지 않는다(도커가 필요한 건 같고 이미지 다운로드 시간만 늘어난다). CI에서는 service 컨테이너로 같은 DB·Redis를 붙인다.
- **모든 Day마다 최소 1개 이상의 새 테스트**를 추가하고, 그 Day의 완료 기준에 해당하는 검증을 테스트로 고정한다.
- 반드시 지킬 테스트 3종(해당 Day에 추가):
  1. 잘못된 상태 전이 → `INVALID_STATUS_TRANSITION`
  2. 같은 `Idempotency-Key` 재요청 → job 1건, 같은 jobId
  3. 워커 2개 동시 클레임 → 같은 job이 두 번 처리되지 않음
- 실행: `./gradlew test`. **실패를 숨기지 않는다.** `--tests`로 일부만 돌렸으면 전체를 돌린 게 아니라고 밝힌다.

---

## 9. 보안·비밀값 규칙

- 비밀값은 `.env`(gitignore 대상)와 **환경변수**로만: `DB_*`, `REDIS_*`, `JWT_SECRET`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GEMINI_API_KEY`, `MINIO_*`.
- 기본 JWT secret은 `local` 프로파일에서만 쓰는 더미값이고, `prod`/그 외 프로파일에서 기본값이면 **기동 실패**하게 만든다.
- 구글 OAuth2 클라이언트 정보가 없을 때 앱이 죽지 않도록 **`@ConditionalOnProperty`로 OAuth2 로그인만 비활성**되게 한다(나머지 기능은 그대로). 이때 "무엇을 채우면 켜지는지"를 로그·README에 남긴다.
- 응답·로그·에러 메시지에 스택트레이스·토큰·개인정보를 넣지 않는다.
- 생성 코드를 그대로 신뢰하지 않는다. 작업 마무리 전 **스스로 점검**해서 결과에 적는다: 하드코딩 시크릿 없음 / 모든 신규 엔드포인트에 권한·소유권 체크 있음 / 락은 `finally` 해제 / 외부 호출이 트랜잭션 밖 / 인덱스가 실제 조회 조건과 맞음.

---

## 10. 작업 절차 (매 세션 고정)

1. **시작**: `git status`와 현재 Day의 완료 기준을 확인하고, 이번에 할 일을 3~6개 불릿으로 먼저 제시한다(사용자 확인 없이 바로 구현해도 되지만, 범위가 늘어나면 먼저 묻는다).
2. **구현**: 한 기능 → 한 커밋 단위. 기존 코드를 고칠 때는 왜 고치는지 먼저 밝힌다.
3. **검증**: `docker compose up -d` → `./gradlew test` → 필요하면 `curl`로 실제 응답 확인. **출력 원문(성공/실패, 테스트 개수)을 보고에 붙인다.**
4. **자기 점검**: 9장의 5개 항목 + "면접에서 이 코드를 한 줄씩 설명할 수 있는가"를 스스로 점검하고, 약한 곳을 지적한다.
5. **보고**: 11장 형식으로 쓴다.
6. **커밋**: 커밋 메시지는 `feat: 생성 요청 멱등 처리(유니크+락)`처럼 무엇을 왜 했는지 보이게. `git push`는 사용자가 요청했을 때만 한다.

커밋 전 금지: `git push --force`, `git reset --hard`, 다른 저장소·브랜치 건드리기, `.env`·키 파일 스테이징, 테스트 비활성화(`@Disabled`, `-x test`)로 초록불 만들기.

---

## 11. 보고 형식 (매 작업 끝에 이 3개를 반드시)

**① 무엇을 왜 이렇게 설계했나 (대안 대비)**
- 3~6줄. "A로 했다. B 대신 A인 이유는 …" 형태. 새로 만든 클래스·테이블·설정 키를 이름으로 언급.

**② 면접에서 나올 꼬리질문 1개 + 핵심 답**
- 질문 1줄, 답 3문장 이내. 실제 코드 위치(클래스·메서드)를 함께 적어 내가 열어볼 수 있게 한다.

**③ 내가 직접 눈으로 확인하는 방법 1~2줄**
- 복사해서 바로 붙일 수 있는 명령 또는 Swagger/curl 호출. 기대 결과(상태코드·응답 필드)를 함께 적는다.

추가로 매번: **"이번에 하지 않은 것 / 확인 못 한 것"** 1~2줄. (예: "kind는 Docker Desktop Kubernetes 미설정으로 apply 미확인")

---

## 12. Day 1 ~ Day 7 로드맵

각 Day의 완료 기준을 만족하면 그 Day는 끝난 것이다. 다음 Day 기능을 미리 만들지 않는다.

### Day 1 — 뼈대 (완료)
- 범위: Gradle·Boot 3.5·compose(postgres·redis·minio)·Flyway V1(6테이블)·`ContentStatus` 전이표·테스트.
- 완료 기준: `docker compose up -d` → `/actuator/health` 200, `\dt`로 테이블 6개, `./gradlew test` 통과.
- 커밋: `feat: 1일차 뼈대 — Gradle·Spring Boot 3.5, compose, Flyway V1, 상태 전이표` (이미 push됨)

### Day 2 — 회원·인증 (Member + Security + JWT/OAuth2) (완료)
- 범위: `Member` 엔티티·리포지토리(역할 `CREATOR/REVIEWER/ADMIN`), 공통 응답·에러 규약(`ApiResponse`, `BusinessException`, `@RestControllerAdvice`), Spring Security 6 설정(stateless, `/actuator/health`·`/oauth2/**`·`/api/auth/refresh` 공개), JWT 발급·검증(access 30분 / refresh 7일 Redis), `/api/auth/refresh`·`/api/auth/logout`·`/api/me`, 구글 OAuth2 로그인(성공 시 회원 upsert 후 JWT 발급, 클라이언트 정보 없으면 비활성), `@PreAuthorize` 기반 역할 검사.
- 완료 기준: 토큰 없이 보호 API 401 / CREATOR 토큰으로 200 / REVIEWER 토큰으로 CREATOR 전용 API 403 / refresh로 access 재발급 성공 / 테스트 통과.
- 커밋: `feat: 회원·JWT 인증과 역할 기반 접근 제어`

### Day 3 — 콘텐츠 CRUD·캐시·멱등 (완료)
- 범위: `Content` 엔티티·리포지토리, 도메인 `changeStatus`, 콘텐츠 생성·목록(페이징·상태 필터)·상세·수정(본인만, 낙관적 락 `@Version`), Redis 캐시(상세 60초, 수정·승인·발행 시 evict), 생성 요청 API(202) + `Idempotency-Key` 유니크 + Redis 분산 락(값 비교 해제), `GET /api/jobs/{id}`.
- 완료 기준: 같은 키 재요청 시 job 1건·같은 jobId / 다른 키는 각각 job 생성 / 잘못된 전이 400 / 상세 2회 조회 시 두 번째가 캐시에서 응답 / 테스트 통과.
- 커밋: `feat: 콘텐츠 CRUD와 생성 요청 멱등 처리(유니크+분산 락)`

### Day 4 — 워커·LLM·재시도·비용 (완료)
- 범위: `@Profile("worker")` 폴러(3초, 배치 10, `FOR UPDATE SKIP LOCKED`), 클레임→RUNNING(짧은 트랜잭션)→LLM 호출(트랜잭션 밖)→결과 저장, `LlmClient` 인터페이스 + `FakeLlmClient`/`GeminiLlmClient`, 지수 백오프 재시도(2·4초, 3회)와 `FAILED`, 토큰·비용·지연 계측, `application-worker.yml`·`application-api.yml` 프로파일 파일.
- 완료 기준: 생성 요청 후 job이 `REVIEW_REQUESTED`까지 도달(콘텐츠 상태도 함께) / 일부러 실패시켜 `RETRYING`→`FAILED` 확인 / 워커 2개 동시 실행 시 중복 처리 0건 / 토큰·비용·지연이 job에 저장 / 테스트 통과.
- 커밋: `feat: 워커 폴링(SKIP LOCKED)과 LLM 호출 재시도·비용 계측`

### Day 5 — 검수·발행·감사·자산 (완료)
- 범위: 승인/반려(반려 사유 필수, REVIEWER만), 발행(ADMIN만, `published_at` 기록), `audit_log` 기록(AOP 또는 서비스 명시 호출) + 조회용 내부 메서드, MinIO presigned PUT URL 발급(버킷 `contentops-assets`, 10분) + `asset` 메타 저장, 비용 집계 API(일별 토큰·비용·평균 지연·실패율), 캐시 evict 연결.
- 완료 기준: 승인 전 발행 시도 400 / 반려 사유 없이 반려 400 / 승인→발행 흐름 성공 / presigned URL로 실제 파일 1개 업로드 후 `asset` 1건 / 집계 API가 오늘 날짜 합계 반환 / audit_log에 전이 3건 이상 / 테스트 통과.
- 커밋: `feat: 사람 검수(HITL)·발행·감사 로그와 자산 presigned URL`

### Day 6 — CI·Docker·Kubernetes (완료)
- 범위: multi-stage `Dockerfile`(JDK 17 build → JRE 17 runtime, 비root 사용자), `.github/workflows/ci.yml`(Java 17 + postgres/redis service + `./gradlew test` + docker build), `k8s/`(namespace, configmap, secret 샘플, deployment-api(replicas 2), deployment-worker(replicas 1), service, ingress), `docker compose`에 `app`(api)·`worker` 서비스 추가.
- 완료 기준: Actions 초록불(테스트+이미지 빌드) / `docker build` 성공 및 이미지 크기 기록 / kind에 apply 후 `kubectl get pods` 전부 Running / Ingress로 `/actuator/health` 200 (kind 미설치·미설정이면 **못 했다고 명시**하고 매니페스트 검증까지만).
- 커밋: `ci: GitHub Actions·multi-stage Dockerfile과 kind 배포 매니페스트`

### Day 7 — 동시성 검증·문서화
- 범위: 100스레드 부하/동시성 테스트(같은 `Idempotency-Key` 100건 → job 1건 / 서로 다른 키 100건 → 워커 2대로 중복 0건), 측정값 기록, README 7칸 마감(한 줄 소개·아키텍처 mermaid·핵심 설계 3개 표·실행 3줄·CI 배지·트러블슈팅 링크·"하지 않은 것"), `docs/adr/0001~0003`, `docs/troubleshooting.md`(실제 겪은 것만), OpenAPI(springdoc) 또는 `docs/api.md`.
- 완료 기준: 동시성 테스트 통과 + 수치(성공/409/200 분포, 소요) 기록 / README만 보고 실행 가능 / ADR 3개 / 트러블슈팅 1~3건(겪은 것만) / 테스트 통과.
- 커밋: `docs: 동시성 검증 결과와 README·ADR·API 문서 마감`

---

## 13. 하지 않을 것 (범위 밖 — 요청받아도 먼저 확인)

프론트엔드 화면(스웨거로 대체), 실제 영상 생성(T2V·I2V), 결제, 알림(메일·푸시), 검색엔진(Elasticsearch), Kafka/RabbitMQ, 마이크로서비스로의 분할, Prometheus+Grafana 풀스택(actuator 노출까지만), 멀티테넌시, 국제화, 관리자 웹 UI, 실제 S3·CloudFront, 운영 배포 자동화(ArgoCD).

이유: 6일 안에 "설명 가능한 깊이"를 유지하기 위해서다. 면접에서 "왜 안 만들었나"에 답할 수 있게 경계를 정해 둔 것이지, 못 만든 것이 아니다.

---

## 14. 막혔을 때

- **명령이 실패하면** 같은 명령을 그대로 반복하지 않는다. 원인을 한 줄로 밝히고 다른 경로를 시도한다(예: Docker 없음 → 문법 검증 + 사용자 PC 실행 안내).
- **환경 때문에 검증이 불가능하면** "무엇을 왜 못 했는지 + 사용자가 한 줄로 확인할 명령"을 남기고 넘어간다. 검증한 척하지 않는다.
- **설계 판단이 갈리면** 5장의 원칙과 1장의 면접 질문 3개로 되돌아가 고른다. 그래도 갈리면 사용자에게 선택지 2개와 추천 1개를 한 번에 제시한다.
- **API 키·클라우드 계정·결제·배포처럼 되돌리기 어려운 일**은 사용자 결정 없이 진행하지 않는다.

---

## 15. 이 프로젝트를 설명할 때 쓰는 문장 (사실 기준)

| 상황 | 쓸 수 있는 문장 | 쓰면 안 되는 문장 |
|---|---|---|
| kind까지 | "Kubernetes(kind) 클러스터에 Deployment·Service·Ingress를 작성·배포해 검증" | "K8s 기반 서비스 운영 경험" |
| LLM 기능 | "LLM 호출 작업의 상태·재시도·사람 승인·토큰/비용 계측을 구현" | "LLM 에이전트 워크플로 프로덕션 운영" |
| 캐시 | "콘텐츠 상세 60초 TTL 캐시와 발행 시 evict 적용" | "Redis Cluster 운영" |
| 동시성 | "Idempotency-Key 유니크 제약과 Redis 락으로 중복 생성을 막고, 워커 2대로 검증" | "수백만 건 트래픽에서 검증" |
| 전체 | "개인 프로젝트로 구현" | "사내 서비스 운영" |

---

## 16. 모바일(폰) 보고 형식 규칙 (최우선 적용)

이 장은 11장보다 우선한다. 11장이 "무엇을 보고할지"라면, 이 장은 "어떤 형태로 출력할지"다. 내용은 11장 그대로 담되 형태만 이 장을 따른다.

- 사용자는 지금 **스마트폰(클로드 듀엣 / Claude 모바일 앱의 Remote Control)** 으로 보고를 확인한다. 화면 폭이 좁고 스크롤이 불편하다.
- **가로가 긴 표, 긴 코드 전문, 장황한 로그 원문은 절대 그대로 출력하지 않는다.**
  - 표가 필요하면 2~3컬럼 이하로 접거나, `파일명:줄번호`로 위치만 알려준다.
  - 코드는 사용자가 직접 실행해야 하는 명령 1~3줄만 코드블록으로 준다. 나머지 코드는 파일 경로로 안내한다.
  - 테스트·빌드 로그는 마지막 결과 줄(성공/실패, 테스트 개수)만 옮겨 적는다. 스택트레이스 전문은 붙이지 않는다.
- 모든 답변과 보고는 **아래 5칸만 세로 불릿으로, 전체 15줄 이내**로 짧게 요약한다.

```text
1) 결과: ✅ 성공 / ❌ 실패 (테스트 N개 통과)
2) 한 일: 변경한 파일명과 핵심만 2~3줄
3) 설계 이유 & 면접 꼬리질문 1개 (답 2줄)
4) 확인 못 한 것 / 막힌 점: 없으면 "없음" 1줄
5) 다음 할 일: 내가 승인하거나 복붙할 것 1가지
```

- 예외는 사용자가 "전체 코드 보여줘", "로그 원문 보여줘", "표로 정리해줘"라고 직접 요청할 때뿐이다. 그때도 요청받은 부분만 보낸다.
- 15줄을 넘길 것 같으면 잘라서 보내고, 상세 내용은 파일(예: `docs/작업노트.md`)이나 커밋 메시지에 남긴 뒤 5)에 그 경로를 적는다.
