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

## 다음 (2일차~)

- 2일차(12/10): `member` 엔티티 + JWT 발급·검증 + Security 설정 + 역할 3개
- 3일차(12/11): 구글 OAuth2 로그인 + refresh 토큰 Redis 저장·재발급 + 공통 응답/에러 규약
- 4일차~: 콘텐츠 CRUD, 생성 요청(202)·워커 폴러, Gemini 연동, 검수(HITL), 감사 로그, 비용 집계

## 하지 않은 것

프론트엔드 화면(스웨거로 대체), 실제 영상 생성(T2V), 결제, 알림, 검색엔진, Kafka, 마이크로서비스 분할, 운영 모니터링 스택(Prometheus·Grafana).
