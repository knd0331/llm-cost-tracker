plugins {
    java
    id("org.springframework.boot") version "3.5.3"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.tokenledger"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

// springdoc-openapi 버전 — BOM 외부 라이브러리이므로 명시
val springdocVersion = "2.8.9"
// Testcontainers 버전 — Spring Boot BOM 에서 관리되므로 생략 가능하나 명시
val testcontainersVersion = "1.21.1"
// jjwt 버전 — Spring Boot BOM 외부이므로 명시
val jjwtVersion = "0.12.6"

dependencies {
    // ── 웹 / REST API ──────────────────────────────
    implementation("org.springframework.boot:spring-boot-starter-web")

    // ── 보안 (Spring Security + JWT) ───────────────
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("io.jsonwebtoken:jjwt-api:$jjwtVersion")
    runtimeOnly("io.jsonwebtoken:jjwt-impl:$jjwtVersion")
    runtimeOnly("io.jsonwebtoken:jjwt-jackson:$jjwtVersion")

    // ── 데이터 접근 ────────────────────────────────
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    runtimeOnly("org.postgresql:postgresql")

    // ── DB 마이그레이션 (Flyway) ───────────────────
    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-database-postgresql")

    // ── 운영 관측성 ────────────────────────────────
    implementation("org.springframework.boot:spring-boot-starter-actuator")

    // ── API 문서 (Swagger UI) ──────────────────────
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:$springdocVersion")
    // Javadoc → OpenAPI 설명 자동 추출: 기존 컨트롤러 한국어 주석을 Swagger 설명으로 노출
    implementation("com.github.therapi:therapi-runtime-javadoc:0.15.0")
    annotationProcessor("com.github.therapi:therapi-runtime-javadoc-scribe:0.15.0")

    // ── 테스트 ─────────────────────────────────────
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation("org.testcontainers:junit-jupiter:$testcontainersVersion")
    testImplementation("org.testcontainers:postgresql:$testcontainersVersion")
}

tasks.withType<Test> {
    useJUnitPlatform()
}
