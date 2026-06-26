package com.tokenledger.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tokenledger.budget.BudgetRepository;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * US-5 보안 통합 테스트.
 *
 * <p>검증 항목:
 * <ol>
 *   <li>POST /auth/login — 올바른 자격증명 → 200 + JWT</li>
 *   <li>POST /auth/login — 잘못된 자격증명 → 401</li>
 *   <li>POST /auth/login — VIEWER 로그인 → 200 + JWT</li>
 *   <li>GET /budgets — 인증 없음 → 401</li>
 *   <li>GET /budgets — VIEWER JWT → 200</li>
 *   <li>POST /budgets — VIEWER JWT → 403</li>
 *   <li>POST /budgets — ADMIN JWT → 201</li>
 *   <li>POST /usage-events — 유효한 X-Api-Key → 201</li>
 *   <li>POST /usage-events — 잘못된 X-Api-Key → 401</li>
 *   <li>POST /usage-events — X-Api-Key 없음 → 401</li>
 * </ol>
 *
 * <p>이중 모드 (BudgetConcurrencyIntegrationTest 패턴 동일):
 * <ul>
 *   <li>TEST_DATASOURCE_URL 있으면 외부 Postgres (gradle-in-docker)</li>
 *   <li>없으면 Testcontainers 로컬 컨테이너 수동 시작</li>
 * </ul>
 *
 * <p>시드 데이터: DataSeeder가 Spring 컨텍스트 시작 시
 * DynamicPropertySource 주입값으로 ADMIN/VIEWER/ApiKey를 멱등 생성한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthSecurityIntegrationTest {

    // ── 고정 테스트 API 키 원문 ──────────────────────────────────────────────
    static final String TEST_API_KEY_RAW = "test-api-key-for-us5-integration";

    // ── Testcontainers 이중 모드 ─────────────────────────────────────────────
    static PostgreSQLContainer<?> POSTGRES;

    static boolean isExternalDbConfigured() {
        return System.getenv("TEST_DATASOURCE_URL") != null;
    }

    @BeforeAll
    static void startContainer() {
        if (!isExternalDbConfigured()) {
            POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("tokenledger_test")
                    .withUsername("test")
                    .withPassword("test");
            POSTGRES.start();
        }
    }

    @AfterAll
    static void stopContainer() {
        if (POSTGRES != null) {
            POSTGRES.stop();
        }
    }

    @DynamicPropertySource
    static void overrideProperties(DynamicPropertyRegistry registry) {
        // JWT 시크릿 (테스트용 32자 이상 고정값)
        registry.add("app.jwt.secret",
                () -> "test-jwt-secret-for-auth-integration-tests-32c");

        // DataSeeder가 사용할 시드 값
        registry.add("app.seed.admin-email", () -> "admin@test.local");
        registry.add("app.seed.admin-password", () -> "adminpass123");
        registry.add("app.seed.api-key", () -> TEST_API_KEY_RAW);
        registry.add("app.seed.viewer-email", () -> "viewer@test.local");
        registry.add("app.seed.viewer-password", () -> "viewerpass123");

        // 데이터소스 설정 (외부 Postgres 또는 Testcontainers)
        String externalUrl = System.getenv("TEST_DATASOURCE_URL");
        if (externalUrl != null) {
            registry.add("spring.datasource.url", () -> externalUrl);
            String user = System.getenv().getOrDefault("TEST_DATASOURCE_USERNAME", "tokenledger");
            String pass = System.getenv().getOrDefault("TEST_DATASOURCE_PASSWORD", "localdevpassword");
            registry.add("spring.datasource.username", () -> user);
            registry.add("spring.datasource.password", () -> pass);
        } else {
            registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
            registry.add("spring.datasource.username", POSTGRES::getUsername);
            registry.add("spring.datasource.password", POSTGRES::getPassword);
        }
    }

    // ── Spring 의존성 주입 ───────────────────────────────────────────────────
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired AppUserRepository appUserRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired BudgetRepository budgetRepository;
    @Autowired ApiKeyRepository apiKeyRepository;

    /** 테스트 간 공유 토큰 (PER_CLASS 인스턴스에서 공유) */
    String adminToken;
    String viewerToken;

    /**
     * Spring 컨텍스트 로드 후, 테스트 시작 전 픽스처를 준비한다.
     *
     * <ol>
     *   <li>VIEWER 사용자 업서트: 공유 DB에서 이전 실행이 잘못된 비밀번호 해시를 남길 수 있어
     *       올바른 비밀번호로 항상 덮어쓴다.</li>
     *   <li>테스트용 예산 삭제: GLOBAL/WEEKLY 예산이 이미 존재하면 409가 반환되므로
     *       매 실행 전 제거한다.</li>
     * </ol>
     *
     * {@code @TestInstance(PER_CLASS)} 덕분에 비정적 {@code @BeforeAll} 에서 {@code @Autowired} 사용 가능.
     */
    @BeforeAll
    void prepareFixtures() {
        // VIEWER 사용자 멱등 업서트
        String viewerEmail = "viewer@test.local";
        String encoded = passwordEncoder.encode("viewerpass123");
        AppUser viewer = appUserRepository.findByEmail(viewerEmail)
                .map(existing -> {
                    existing.setPasswordHash(encoded);
                    return appUserRepository.save(existing);
                })
                .orElseGet(() -> appUserRepository.save(new AppUser(viewerEmail, encoded, "VIEWER")));

        // 테스트용 X-Api-Key 멱등 업서트.
        // 공유 DB 에 이미 다른 활성 키가 존재하면 DataSeeder 는 시드 키 생성을 건너뛰므로
        // (활성 키가 하나라도 있으면 생성하지 않는 조건), 테스트가 직접 키를 보장한다.
        String keyHash = sha256Hex(TEST_API_KEY_RAW);
        if (apiKeyRepository.findByKeyHashAndActiveTrue(keyHash).isEmpty()) {
            apiKeyRepository.save(new ApiKey(viewer, "us5-test-key", keyHash));
        }

        // 이전 테스트 실행이 남긴 예산 전체 삭제 (공유 DB 안정성)
        budgetRepository.deleteAll();
    }

    /** DataSeeder 와 동일한 SHA-256 hex 해시 (X-Api-Key 원문 → key_hash). */
    private static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    // ── 1. ADMIN 로그인 성공 → JWT ───────────────────────────────────────────

    @Test
    @Order(1)
    @DisplayName("POST /auth/login — 올바른 자격증명 → 200 + JWT 토큰")
    void login_validCredentials_returns200WithToken() throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("email", "admin@test.local", "password", "adminpass123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andReturn();

        adminToken = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("token").asText();
        assertThat(adminToken).isNotBlank();
    }

    // ── 2. 잘못된 비밀번호 → 401 ─────────────────────────────────────────────

    @Test
    @Order(2)
    @DisplayName("POST /auth/login — 잘못된 비밀번호 → 401")
    void login_invalidPassword_returns401() throws Exception {
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("email", "admin@test.local", "password", "wrongpassword"))))
                .andExpect(status().isUnauthorized());
    }

    // ── 3. VIEWER 로그인 → JWT ───────────────────────────────────────────────

    @Test
    @Order(3)
    @DisplayName("POST /auth/login — VIEWER 로그인 → 200 + JWT")
    void login_viewer_returns200() throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("email", "viewer@test.local", "password", "viewerpass123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("VIEWER"))
                .andReturn();

        viewerToken = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("token").asText();
        assertThat(viewerToken).isNotBlank();
    }

    // ── 4. 미인증 → 401 ─────────────────────────────────────────────────────

    @Test
    @Order(4)
    @DisplayName("GET /budgets — 인증 없음 → 401")
    void getBudgets_noAuth_returns401() throws Exception {
        mockMvc.perform(get("/budgets"))
                .andExpect(status().isUnauthorized());
    }

    // ── 5. VIEWER GET /budgets → 200 ─────────────────────────────────────────

    @Test
    @Order(5)
    @DisplayName("GET /budgets — VIEWER 인증 → 200")
    void getBudgets_withViewerToken_returns200() throws Exception {
        mockMvc.perform(get("/budgets")
                        .header("Authorization", "Bearer " + resolveViewerToken()))
                .andExpect(status().isOk());
    }

    // ── 6. VIEWER POST /budgets → 403 ────────────────────────────────────────

    @Test
    @Order(6)
    @DisplayName("POST /budgets — VIEWER JWT → 403 (권한 없음)")
    void postBudget_withViewerToken_returns403() throws Exception {
        mockMvc.perform(post("/budgets")
                        .header("Authorization", "Bearer " + resolveViewerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "scope", "GLOBAL", "period", "MONTHLY",
                                "limitAmount", 100.0, "currency", "USD"))))
                .andExpect(status().isForbidden());
    }

    // ── 7. ADMIN POST /budgets → 201 ─────────────────────────────────────────

    @Test
    @Order(7)
    @DisplayName("POST /budgets — ADMIN JWT → 201")
    void postBudget_withAdminToken_returns201() throws Exception {
        mockMvc.perform(post("/budgets")
                        .header("Authorization", "Bearer " + resolveAdminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "scope", "GLOBAL", "period", "WEEKLY",
                                "limitAmount", 50.0, "currency", "USD"))))
                .andExpect(status().isCreated());
    }

    // ── 8. 유효한 X-Api-Key → 201 ────────────────────────────────────────────

    @Test
    @Order(8)
    @DisplayName("POST /usage-events — 유효한 X-Api-Key → 201")
    void postUsageEvent_withValidApiKey_returns201() throws Exception {
        // UUID 기반 eventId: 공유 DB에서 중복 방지 (멱등 재실행 시 200이 아닌 201 보장)
        String uniqueEventId = "auth-test-evt-" + UUID.randomUUID();
        mockMvc.perform(post("/usage-events")
                        .header("X-Api-Key", TEST_API_KEY_RAW)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "eventId", uniqueEventId,
                                "provider", "openai",
                                "model", "gpt-4o",
                                "inputTokens", 100,
                                "outputTokens", 50,
                                "occurredAt", "2025-01-10T12:00:00Z"))))
                .andExpect(status().isCreated());
    }

    // ── 9. 잘못된 X-Api-Key → 401 ────────────────────────────────────────────

    @Test
    @Order(9)
    @DisplayName("POST /usage-events — 잘못된 X-Api-Key → 401")
    void postUsageEvent_withInvalidApiKey_returns401() throws Exception {
        mockMvc.perform(post("/usage-events")
                        .header("X-Api-Key", "invalid-key-does-not-exist")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "eventId", "auth-test-evt-002",
                                "provider", "openai",
                                "model", "gpt-4o",
                                "inputTokens", 100,
                                "outputTokens", 50,
                                "occurredAt", "2025-01-10T12:00:00Z"))))
                .andExpect(status().isUnauthorized());
    }

    // ── 10. X-Api-Key 없음 → 401 ─────────────────────────────────────────────

    @Test
    @Order(10)
    @DisplayName("POST /usage-events — X-Api-Key 헤더 없음 → 401")
    void postUsageEvent_withoutApiKey_returns401() throws Exception {
        mockMvc.perform(post("/usage-events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "eventId", "auth-test-evt-003",
                                "provider", "openai",
                                "model", "gpt-4o",
                                "inputTokens", 100,
                                "outputTokens", 50,
                                "occurredAt", "2025-01-10T12:00:00Z"))))
                .andExpect(status().isUnauthorized());
    }

    // ── 헬퍼 ─────────────────────────────────────────────────────────────────

    /** adminToken 이 없으면 로그인하여 획득한다. */
    private String resolveAdminToken() throws Exception {
        if (adminToken != null) return adminToken;
        MvcResult r = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("email", "admin@test.local", "password", "adminpass123"))))
                .andReturn();
        adminToken = objectMapper.readTree(r.getResponse().getContentAsString())
                .get("token").asText();
        return adminToken;
    }

    /** viewerToken 이 없으면 로그인하여 획득한다. */
    private String resolveViewerToken() throws Exception {
        if (viewerToken != null) return viewerToken;
        MvcResult r = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("email", "viewer@test.local", "password", "viewerpass123"))))
                .andReturn();
        viewerToken = objectMapper.readTree(r.getResponse().getContentAsString())
                .get("token").asText();
        return viewerToken;
    }
}
