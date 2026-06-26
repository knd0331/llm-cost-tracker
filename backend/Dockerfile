# =============================================
# 멀티스테이지 빌드 — TokenLedger 백엔드
# Stage 1: Gradle + JDK 21 로 JAR 빌드
# Stage 2: Eclipse Temurin JRE 21 로 실행
# =============================================

# ── Stage 1: 빌드 ────────────────────────────
FROM gradle:8.10-jdk21 AS builder

WORKDIR /app

# 의존성 캐시 최적화: gradle 파일만 먼저 복사
COPY build.gradle.kts settings.gradle.kts ./

# 소스 복사 후 빌드 (테스트 제외)
COPY src ./src
RUN gradle bootJar --no-daemon -x test

# ── Stage 2: 런타임 ───────────────────────────
FROM eclipse-temurin:21-jre

WORKDIR /app

# 비루트 사용자로 실행 (보안)
RUN groupadd -r appuser && useradd -r -g appuser appuser

COPY --from=builder /app/build/libs/*.jar app.jar

RUN chown appuser:appuser app.jar
USER appuser

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
