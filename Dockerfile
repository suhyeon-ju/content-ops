# syntax=docker/dockerfile:1
# multi-stage: JDK 로 빌드하고 JRE 만 남긴다 — 컴파일러·Gradle 캐시가 실행 이미지에 들어가지 않는다.

# ---- 1) build ----
FROM eclipse-temurin:17-jdk-jammy AS build
WORKDIR /workspace

# 의존성 해석을 소스 복사보다 먼저 한다. build.gradle 이 그대로면 이 레이어가 캐시돼 소스만 바꾼 빌드가 빨라진다.
COPY gradlew settings.gradle build.gradle gradle.properties ./
COPY gradle gradle
RUN chmod +x gradlew && ./gradlew --no-daemon dependencies > /dev/null

COPY src src
# bootJar 는 test 에 의존하지 않는다. 테스트는 DB·Redis 가 있는 CI 잡에서 따로 돌린다(-x test 로 건너뛰는 것이 아님).
RUN ./gradlew --no-daemon bootJar \
 && java -Djarmode=tools -jar build/libs/app.jar extract --layers --launcher --destination /workspace/extracted

# ---- 2) runtime ----
FROM eclipse-temurin:17-jre-jammy
WORKDIR /app

# 비root 사용자. 숫자 UID 로 두어야 K8s runAsNonRoot 가 이미지만 보고도 root 가 아님을 확인할 수 있다.
RUN groupadd --system --gid 10001 app && useradd --system --uid 10001 --gid app --no-create-home app

# 레이어 순서 = 바뀌는 빈도 순(라이브러리 → 로더 → 스냅샷 → 내 코드). 코드만 바뀌면 마지막 레이어만 새로 받는다.
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

USER 10001
EXPOSE 8080 8081
# 컨테이너 메모리 한도에 맞춰 힙을 잡는다(고정 -Xmx 대신). 프로파일은 실행 환경이 SPRING_PROFILES_ACTIVE 로 정한다.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
