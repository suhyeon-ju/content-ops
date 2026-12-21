# 트러블슈팅 기록

이 문서에는 실제로 겪고 재현한 것만 적는다.
각 항목은 "증상 → 원인 → 해결 → 왜 이 방법인가 → 검증" 순서로 쓴다.

---

## #1 `minio/minio` 이미지를 받을 수 없음 (2026-12-15 발견 → 2026-12-19 해결)

- **증상**
  - `docker compose up -d`를 실행하면 `pull access denied for minio/minio, repository does not exist`가 난다.
  - 같은 PC에서 `postgres:16-alpine`과 `redis:7-alpine`은 정상으로 받아진다.
- **원인**
  - Docker Hub 접속 문제는 아니다. `minio/minio` 저장소 자체를 받을 수 없다.
  - 고정 태그(`RELEASE.2025-04-22...`)와 `quay.io/minio/minio`도 manifest 조회에 실패했다.
  - `bitnami/minio`도 실패했다.
- **대체 후보** (`docker manifest inspect`로 받을 수 있는지만 확인함, 2026-12-16)

  | 이미지 | 판단 |
  |---|---|
  | `pgsty/minio:RELEASE.2026-08-04T00-00-00Z` | **1순위**. MinIO 커뮤니티 포크(Docker Hub 설명: "Community-maintained fork of minio/minio"). 같은 `minio server` 바이너리라 compose의 command·env·포트를 그대로 쓸 수 있을 것으로 본다. 태그로 버전을 고정할 수 있다. |
  | `bitnamilegacy/minio` | 업데이트가 멈춘 보관용 이미지다. 보안 패치가 없다. |
  | `cgr.dev/chainguard/minio` | 무료로는 `latest`만 쓸 수 있어서 버전을 고정할 수 없다. |
  | `rustfs/rustfs`, `chrislusf/seaweedfs` | S3 호환이지만 MinIO가 아니다. CLAUDE.md 2장의 확정 스택이 바뀐다. |

- **추가 확인 (2026-12-16)**
  - 사용자가 지정한 `quay.io/minio/minio:RELEASE.2025-09-07T16-13-09Z`도 pull에 실패했다. `401 Unauthorized`.
  - `:latest`도 같고, `https://quay.io/api/v1/repository/minio/minio` API도 401이다. 태그 문제가 아니라 저장소에 익명으로 접근할 수 없는 상태다.
  - 이 PC에는 quay 로그인 정보가 없다.
- **해결 (2026-12-19)**
  - 사용자 결정에 따라 `docker-compose.yml`의 minio 이미지를 `pgsty/minio:RELEASE.2026-08-04T00-00-00Z`로 바꿨다. command·env·포트·볼륨은 그대로 두었다.
- **검증**
  - `docker compose up -d` 후 `curl http://localhost:9000/minio/health/live`가 200을 반환했다.
  - `./gradlew test --rerun-tasks`: 89개 통과, skipped 0. 전에 건너뛰던 실제 업로드 테스트도 통과했다(PUT 200, 신고와 다른 크기는 403).
- **왜 MinIO 포크인가**
  - 코드는 `AssetStorage` 인터페이스 뒤에서 S3 API만 쓴다. 그래서 서버 구현이 같은 계열이면 앱과 문서를 바꿀 필요가 없다.
  - 스택을 SeaweedFS 같은 다른 제품으로 바꾸면 "왜 바꿨나"라는 설명 비용이 커진다.

---

## #2 `generation_job.next_retry_at`가 NULL이면 job이 영원히 처리되지 않음 (2026-12-15 발견 → 2026-12-16 V2로 해결)

- **증상** (Day 1 코드 리뷰에서 발견, V1 DB에서 재현)
  - `next_retry_at` 없이 QUEUED job을 INSERT한 뒤 워커 클레임 조건으로 조회했다.
  - 결과는 `claimable rows = 0`이었고, `next_retry_at is null` 행은 1건이었다.
- **원인**
  - V1에서 `next_retry_at`는 NULL을 허용하고 기본값이 없다.
  - 클레임 쿼리(CLAUDE.md 5장 ③)는 `next_retry_at <= now()`이다.
  - SQL에서 `NULL <= now()`는 참이 아니라 NULL이므로 WHERE 조건을 통과하지 못한다.
- **해결**: `V2__fix_generation_job_claim_and_idempotency.sql`
  - 기존 NULL 행은 `created_at`으로 채운다.
  - `default now()`를 준다.
  - `not null`로 바꾼다.
- **왜 앱 코드가 아니라 DB인가**
  - "INSERT할 때 now()를 넣는다"를 앱 규칙으로만 두면, 누군가 빠뜨리는 순간 아무 에러 없이 job이 사라진다. 이렇게 조용히 실패하는 버그가 가장 찾기 어렵다.
  - DB 기본값과 NOT NULL로 두면 실수할 수 있는 경로 자체가 없어진다.
  - 쿼리를 `coalesce(next_retry_at, created_at) <= now()`로 바꾸는 대안도 있었다. 하지만 이렇게 하면 `(status, next_retry_at)` 인덱스를 제대로 쓸 수 없어서 택하지 않았다.
- **검증**: `GenerationJobSchemaTest` — "next_retry_at 없이 넣은 QUEUED job도 워커 클레임 쿼리에 잡힌다" 통과.

---

## #3 Idempotency-Key가 테이블 전체에서 unique라 다른 콘텐츠와 충돌함 (2026-12-15 발견 → 2026-12-16 V2로 해결)

- **증상** (V1 DB에서 재현)
  - 서로 다른 콘텐츠 2개가 같은 키 `k`로 job을 INSERT했다.
  - 두 번째 INSERT에서 `duplicate key value violates unique constraint "generation_job_idempotency_key_key"`가 났다.
- **원인과 위험**
  - 5장 ②의 규칙은 "유니크 위반이면 기존 job을 찾아 200 + 같은 jobId"이다.
  - 키가 테이블 전체에서 unique이면 이 규칙이 **다른 사람 콘텐츠의 jobId를 돌려주게 된다**. 정보 노출이고, 동시에 정상 요청이 처리되지 않는 문제다.
  - 클라이언트가 UUID를 쓰면 충돌은 드물다. 하지만 키는 클라이언트가 정하는 값이라 서버가 그 품질을 믿을 수 없다.
- **해결**
  - V2에서 `unique (idempotency_key)`를 지웠다.
  - 대신 `uk_job_content_idempotency unique (content_id, idempotency_key)`를 추가했다.
- **왜 콘텐츠 단위인가**
  - 멱등 키가 식별하는 것은 "이 콘텐츠에 대한 이 생성 요청"이다.
  - 생성 요청은 콘텐츠 소유자(CREATOR 본인)만 할 수 있다. 그래서 콘텐츠 범위가 곧 요청자 범위와 같고, `member_id`를 키에 더 넣을 필요가 없다.
  - Day 3 구현은 `(contentId, key)`로 기존 job을 찾으면 된다.
- **검증**: `GenerationJobSchemaTest`
  - "같은 콘텐츠 + 같은 키 → 유니크 위반" 통과.
  - "다른 콘텐츠 + 같은 키 → 각각 생성" 통과.

---

## (개선) health 상세 정보 노출 축소 (2026-12-16)

- **변경 전**: `show-details: always`였다. 로그인하지 않은 요청에도 디스크 경로, DB 종류, Redis 버전이 노출됐다.
- **변경 후**: `when-authorized`로 바꿨다. 이제 비로그인 응답은 `{"status":"UP"}`뿐이다.
- **이유**: K8s probe는 `status`만 보면 된다. 공격자에게 인프라 정보를 줄 이유가 없다.
- **검증**: bootRun 후 curl을 호출해 HTTP 200 `{"status":"UP"}`를 확인했다.

---

## #4 Windows 체크아웃의 `gradlew`가 CRLF라 컨테이너 빌드 실패 (2026-12-21 발견·해결)

- **증상**: `docker build`의 `./gradlew dependencies` 단계가 exit 127로 실패했다.
- **원인**: Windows git(autocrlf)이 `gradlew`를 CRLF로 체크아웃했다. 리눅스 셸은 첫 줄을 `#!/bin/sh\r`로 읽고 인터프리터를 찾지 못한다. `git ls-files --eol gradlew` 결과가 `i/lf w/crlf`였다(저장소 안은 LF, 작업 트리만 CRLF).
- **해결**: `.gitattributes`에 `gradlew text eol=lf`를 넣고 다시 체크아웃했다. Dockerfile에서 `sed`로 고치지 않은 이유는 저장소 규칙으로 고정해야 다른 PC에서도 재발하지 않기 때문이다.
- **검증**: `w/lf` 확인 → `docker build` 성공. CI(ubuntu)도 통과했다.

## #5 kind 첫 배포에서 앱 파드가 각 2회 재시작 (2026-12-21 관찰, 의도적으로 유지)

- **증상**: `kubectl get pods`에서 api·worker의 RESTARTS가 2였다. 최종 상태는 모두 Running이다.
- **원인**: 앱이 postgres보다 먼저 떠서 Flyway가 `Connection to postgres:5432 refused`로 실패했고, 프로세스가 종료됐다. K8s가 재시작했고, 그 사이 postgres가 준비돼 3번째 기동에 성공했다.
- **판단**: K8s에는 compose의 `depends_on` 같은 기동 순서 보장이 없다. 재시작으로 수렴하는 것이 표준 동작이라 그대로 둔다. initContainer로 DB를 기다리게 할 수도 있지만, 운영에서 DB는 이미 떠 있는 관리형이라 이 문제는 kind 전용 인프라(`k8s/dev/infra.yaml`)에서만 생긴다.
- **참고**: api 2대와 worker가 동시에 Flyway를 실행해도 PostgreSQL advisory lock 때문에 마이그레이션은 한 번만 적용된다.
