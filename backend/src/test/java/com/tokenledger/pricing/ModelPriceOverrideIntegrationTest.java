package com.tokenledger.pricing;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PUT /model-prices/{provider}/{model} 통합 테스트.
 *
 * <p>검증 항목:
 * <ol>
 *   <li>단가 없을 때 PUT → 200 + 단가 생성</li>
 *   <li>같은 경로·바디로 2회 PUT → 멱등 (행 1개 유지)</li>
 *   <li>다른 단가로 PUT → 단가 업데이트됨</li>
 *   <li>VIEWER 토큰으로 PUT → 403</li>
 * </ol>
 *
 * <p>이중 모드:
 * <ul>
 *   <li>TEST_DATASOURCE_URL 있으면 외부 Postgres (gradle-in-docker)</li>
 *   <li>없으면 Testcontainers 로컬 컨테이너 자동 기동</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ModelPriceOverrideIntegrationTest {

    // ── 테스트 픽스처 상수 ────────────────────────────────────────────────────
    static final String TEST_PROVIDER = "test-provider";
    static final String TEST_MODEL    = "put-test-model";
    static final String PUT_URL       = "/model-prices/" + TEST_PROVIDER + "/" + TEST_MODEL;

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
        registry.add("app.jwt.secret",
                () -> "test-jwt-secret-for-auth-integration-tests-32c");
        registry.add("app.seed.admin-email",   () -> "admin@test.local");
        registry.add("app.seed.admin-password", () -> "adminpass123");
        registry.add("app.seed.api-key",       () -> "put-test-api-key-value");
        registry.add("app.seed.viewer-email",   () -> "viewer@test.local");
        registry.add("app.seed.viewer-password", () -> "viewerpass123");
        registry.add("app.price-sync.scheduled-enabled", () -> "false");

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

    // ── Spring 의존성 ────────────────────────────────────────────────────────
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired ModelPriceRepository modelPriceRepository;

    /** 테스트 간 공유 JWT 토큰 */
    String adminToken;
    String viewerToken;

    /**
     * Spring 컨텍스트 로드 후 테스트 픽스처를 준비한다.
     * 테스트 provider·model 조합의 기존 단가를 삭제하여 테스트 격리를 보장한다.
     */
    @BeforeAll
    void prepareFixtures() {
        List<ModelPrice> existing = modelPriceRepository.findAll().stream()
                .filter(mp -> TEST_PROVIDER.equals(mp.getProvider())
                           && TEST_MODEL.equals(mp.getModel()))
                .toList();
        modelPriceRepository.deleteAll(existing);
    }

    // ── 1. 단가 없을 때 PUT → 200 + 생성 ────────────────────────────────────

    @Test
    @Order(1)
    @DisplayName("PUT /model-prices/{provider}/{model} — 단가 없을 때 새로 생성, 200 반환")
    void put_createsPrice_whenNoneExists() throws Exception {
        mockMvc.perform(put(PUT_URL)
                        .header("Authorization", "Bearer " + resolveAdminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "inputPricePer1k",  "0.002500",
                                "outputPricePer1k", "0.010000"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value(TEST_PROVIDER))
                .andExpect(jsonPath("$.model").value(TEST_MODEL))
                .andExpect(jsonPath("$.inputPricePer1k").isNotEmpty())
                .andExpect(jsonPath("$.outputPricePer1k").isNotEmpty());
    }

    // ── 2. 같은 바디로 2회 PUT → 멱등 ────────────────────────────────────────

    @Test
    @Order(2)
    @DisplayName("PUT /model-prices/{provider}/{model} — 같은 바디 2회 호출 시 멱등 (행 1개 유지)")
    void put_sameBodyTwice_isIdempotent() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "inputPricePer1k",  "0.002500",
                "outputPricePer1k", "0.010000"
        ));

        mockMvc.perform(put(PUT_URL)
                        .header("Authorization", "Bearer " + resolveAdminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        mockMvc.perform(put(PUT_URL)
                        .header("Authorization", "Bearer " + resolveAdminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        // 당일 effective_from 이 동일하므로 ON CONFLICT DO UPDATE → 행 1개만 존재해야 함
        long count = modelPriceRepository.findAll().stream()
                .filter(mp -> TEST_PROVIDER.equals(mp.getProvider())
                           && TEST_MODEL.equals(mp.getModel()))
                .count();
        assertThat(count).isEqualTo(1);
    }

    // ── 3. 다른 단가로 PUT → 업데이트 ─────────────────────────────────────────

    @Test
    @Order(3)
    @DisplayName("PUT /model-prices/{provider}/{model} — 다른 단가로 호출 시 단가 업데이트됨")
    void put_differentBody_updatesCurrentPrice() throws Exception {
        mockMvc.perform(put(PUT_URL)
                        .header("Authorization", "Bearer " + resolveAdminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "inputPricePer1k",  "0.005000",
                                "outputPricePer1k", "0.020000"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value(TEST_PROVIDER))
                .andExpect(jsonPath("$.model").value(TEST_MODEL));

        // 현재 단가가 새 값으로 교체됐는지 리포지토리에서 직접 확인
        var latest = modelPriceRepository.findLatestPerModel().stream()
                .filter(mp -> TEST_PROVIDER.equals(mp.getProvider())
                           && TEST_MODEL.equals(mp.getModel()))
                .findFirst();
        assertThat(latest).isPresent();
        assertThat(latest.get().getInputPricePer1k())
                .isEqualByComparingTo("0.005000");
        assertThat(latest.get().getOutputPricePer1k())
                .isEqualByComparingTo("0.020000");
    }

    // ── 4. VIEWER → 403 ──────────────────────────────────────────────────────

    @Test
    @Order(4)
    @DisplayName("PUT /model-prices/{provider}/{model} — VIEWER 인증 → 403 (권한 없음)")
    void put_withViewerToken_returns403() throws Exception {
        mockMvc.perform(put(PUT_URL)
                        .header("Authorization", "Bearer " + resolveViewerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "inputPricePer1k",  "0.001000",
                                "outputPricePer1k", "0.005000"
                        ))))
                .andExpect(status().isForbidden());
    }

    // ── 헬퍼 ──────────────────────────────────────────────────────────────────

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
