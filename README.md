# ContentOps — AI 콘텐츠 검수·발행 백오피스

콘텐츠를 생성하고(LLM) → 검수하고(사람) → 발행하는 백오피스 API. Spring Boot 3 / Java 17 / PostgreSQL / Redis / MinIO.

## 1일차 로컬 실행 (3줄)

```bash
docker compose up -d
./gradlew bootRun
curl http://localhost:8080/actuator/health
```

마지막 줄이 `{"status":"UP"}` 이면 DB(Flyway 마이그레이션 포함)·앱이 같이 떠 있는 것이다.

## 준비물

- JDK 17
- Docker Desktop (또는 docker + compose 플러그인)

## 지금 들어 있는 것 (1일차 범위)

| 위치 | 내용 |
|---|---|
| `build.gradle` | Gradle + Spring Boot 3.5.16, Java 17, web·JPA·validation·actuator·Redis·Flyway·PostgreSQL·Lombok |
| `docker-compose.yml` | `postgres:16-alpine`(DB `contentops`), `redis:7-alpine`, `minio`(API 9000 / 콘솔 9001) |
| `src/main/resources/application.yml` | DB·Redis 기본 접속값(환경변수 `DB_URL`·`DB_USERNAME`·`DB_PASSWORD`·`REDIS_HOST`·`REDIS_PORT` 로 덮어쓰기), `/actuator/health` 노출 |
| `src/main/resources/db/migration/V1__init.sql` | 6 테이블(`member`, `content`, `generation_job`, `review`, `audit_log`, `asset`) + 인덱스 4개 |
| `src/main/java/com/contentops/ContentOpsApplication.java` | 앱 진입점 |
| `src/main/java/com/contentops/content/domain/ContentStatus.java` | 7개 상태 + 허용 전이표(`canTransitionTo`) |
| `src/test/java/.../ContentStatusTest.java` | 위 전이표 검증 테스트 |

패키지는 `common`·`auth`·`content`·`job`·`review`·`metrics` 로 나눌 예정이고, 1일차에는 `content.domain` 만 있다.

## 1일차 완료 기준 확인

```bash
# 테이블 6개 + 인덱스 4개가 만들어졌는지
docker compose exec postgres psql -U contentops -d contentops -c '\dt'
docker compose exec postgres psql -U contentops -d contentops -c "select version, description, success from flyway_schema_history"

# 상태 전이표 테스트
./gradlew test
```

## 2일차: 인증 (JWT + 구글 OAuth2 + 역할)

- 구글 로그인으로 최초 인증 → 서버가 JWT(access 30분 / refresh 7일)를 발급 → 이후 API 는 `Authorization: Bearer <access>` 로 호출.
- refresh 는 Redis `refresh:{memberId}` 에 jti 만 저장하고, 재발급마다 회전한다(한 번 쓴 refresh 재사용 시 401).
- 역할: `CREATOR`(가입 기본) / `REVIEWER` / `ADMIN`. 역할 변경 API 는 없다 → DB 에서 직접:
  `docker compose exec postgres psql -U contentops -d contentops -c "update member set role='ADMIN' where email='you@gmail.com'"`
- 에러 응답은 항상 `{"code","message","traceId"}` (예: 토큰 없이 `/api/me` → 401 `UNAUTHORIZED`).

### 구글 로그인 켜기

키가 없으면 **구글 로그인만 꺼지고** 앱은 정상 기동한다(로그에 `구글 OAuth2 로그인 비활성` 출력).
켜려면 구글 클라우드 콘솔에서 OAuth 클라이언트(웹 애플리케이션)를 만들고,
승인된 리디렉션 URI 에 `http://localhost:8080/login/oauth2/code/google` 을 넣은 뒤 `.env` 에 채운다.

```bash
cp .env.example .env   # GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET 채우기 (.env 는 커밋되지 않는다)
./gradlew bootRun
# 브라우저로 http://localhost:8080/oauth2/authorization/google → 로그인 후 JSON 으로 토큰이 온다
```

### JWT secret

- 프로파일 없이 실행하면 `local` 로 뜨고 local 전용 더미 secret 을 쓴다.
- 그 외 프로파일(`prod` 등)은 `JWT_SECRET`(32바이트 이상)이 없거나 더미값이면 **기동이 실패**한다.

## 다음

- 3일차: 콘텐츠 CRUD·캐시, 생성 요청(202) + Idempotency-Key + Redis 분산 락
- 4일차: 워커 폴러(SKIP LOCKED)·LLM 호출·재시도·비용 계측
- 5일차: 검수·발행·감사 로그·자산 presigned URL / 6일차: CI·Docker·kind / 7일차: 동시성 검증·문서

## 하지 않은 것

프론트엔드 화면(스웨거로 대체), 실제 영상 생성(T2V), 결제, 알림, 검색엔진, Kafka, 마이크로서비스 분할, 운영 모니터링 스택(Prometheus·Grafana).
