package com.tokenledger.usage;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 기능 ② 통합 테스트: 비용 이상치 탐지(anomaly detection) end-to-end.
 *
 * <p>이중 모드 패턴 (rollup/forecast 통합 테스트와 동일):
 * - TEST_DATASOURCE_URL 환경변수 있으면 외부 throwaway Postgres 사용 (gradle-in-docker)
 * - 없으면 Testcontainers 로 자동 시작 (로컬 개발)
 *
 * <p>시드(usage_event): 한 모델(gpt-mini)의 평평한 baseline 여러 일 + 명백한 급등 1일.
 * recomputeAll() 로 rollup 채운 뒤 detectAll() → 그 급등 일자에 MODEL 스코프 cost_anomaly
 * 행이 생겨야 하며, 재실행해도 멱등(중복 없음)이어야 한다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({UsageRollupService.class, AnomalyDetectionService.class})
class AnomalyDetectionServiceIntegrationTest {

    static PostgreSQLContainer<?> POSTGRES;

    private static boolean isExternalDbConfigured() {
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
        if (POSTGRES != null && POSTGRES.isRunning()) {
            POSTGRES.stop();
        }
    }

    @DynamicPropertySource
    static void overrideDataSourceProperties(DynamicPropertyRegistry registry) {
        String externalUrl = System.getenv("TEST_DATASOURCE_URL");
        if (externalUrl != null) {
            registry.add("spring.datasource.url", () -> externalUrl);
            String user = System.getenv().getOrDefault("TEST_DATASOURCE_USERNAME", "tokenledger");
            String pass = System.getenv().getOrDefault("TEST_DATASOURCE_PASSWORD", "localdevpassword");
            registry.add("spring.datasource.username", () -> user);
            registry.add("spring.datasource.password", () -> pass);
        } else if (POSTGRES != null) {
            registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
            registry.add("spring.datasource.username", POSTGRES::getUsername);
            registry.add("spring.datasource.password", POSTGRES::getPassword);
        }
    }

    @Autowired
    private UsageEventRepository usageEventRepository;

    @Autowired
    private UsageRollupService rollupService;

    @Autowired
    private AnomalyDetectionService anomalyDetectionService;

    @Autowired
    private CostAnomalyRepository costAnomalyRepository;

    private static final String SPIKE_MODEL = "gpt-mini-anomaly";
    // 급등 일자: baseline 보다 충분히 뒤(>= minPrior 일 prior 확보)
    private static final LocalDate SPIKE_DATE = LocalDate.of(2026, 1, 18);

    // 10:00 UTC 이벤트 — UTC 일자 == 시각의 날짜
    private static OffsetDateTime at(int day) {
        return OffsetDateTime.of(2026, 1, day, 10, 0, 0, 0, ZoneOffset.UTC);
    }

    @BeforeEach
    void seedData() {
        usageEventRepository.deleteAll();

        // gpt-mini-anomaly baseline: 1/10~1/16, 매일 약 $4 (소폭 변동 → stddev>0)
        seedEvent("an-01", at(10), new BigDecimal("4.000000"));
        seedEvent("an-02", at(11), new BigDecimal("5.000000"));
        seedEvent("an-03", at(12), new BigDecimal("4.000000"));
        seedEvent("an-04", at(13), new BigDecimal("3.000000"));
        seedEvent("an-05", at(14), new BigDecimal("5.000000"));
        seedEvent("an-06", at(15), new BigDecimal("4.000000"));
        seedEvent("an-07", at(16), new BigDecimal("4.000000"));
        // 급등일 1/18: 약 $30 (~7배) — MODEL 서브시리즈에선 통계적으로 극단(z 매우 큼)
        seedEvent("an-spike", at(SPIKE_DATE.getDayOfMonth()), new BigDecimal("30.000000"));
    }

    private void seedEvent(String eventId, OffsetDateTime occurredAt, BigDecimal cost) {
        usageEventRepository.save(new UsageEvent(
                eventId, "openai", SPIKE_MODEL,
                1000L, 500L, cost, false,
                "project-anomaly", occurredAt, null));
    }

    @Test
    @DisplayName("detectAll: 급등 일자에 MODEL 스코프 이상치 행이 생성된다")
    void detectAll_createsModelScopeAnomalyForSpikeDay() {
        rollupService.recomputeAll();

        int detected = anomalyDetectionService.detectAll();

        // 최소 1건 이상 탐지 (MODEL 급등 포함)
        assertThat(detected).isGreaterThanOrEqualTo(1);

        List<CostAnomaly> all = costAnomalyRepository.findAll();
        // 급등 일자 + MODEL 스코프 + scope_key=SPIKE_MODEL 행이 존재해야 한다
        CostAnomaly modelAnomaly = all.stream()
                .filter(a -> "MODEL".equals(a.getScope())
                        && SPIKE_MODEL.equals(a.getScopeKey())
                        && SPIKE_DATE.equals(a.getUsageDate()))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "급등 일자의 MODEL 스코프 이상치가 없습니다. 탐지된 행: " + all));

        // 관측치는 급등 비용, baseline 은 그보다 훨씬 작고, z 는 임계(3.0) 이상
        assertThat(modelAnomaly.getObserved()).isEqualByComparingTo(new BigDecimal("30.000000"));
        assertThat(modelAnomaly.getBaseline()).isLessThan(new BigDecimal("10.000000"));
        assertThat(modelAnomaly.getZScore()).isGreaterThanOrEqualTo(new BigDecimal("3.0"));
    }

    @Test
    @DisplayName("detectAll: 두 번 실행해도 행 수가 동일하다 (멱등 — ON CONFLICT UPSERT)")
    void detectAll_isIdempotent() {
        rollupService.recomputeAll();

        anomalyDetectionService.detectAll();
        long firstCount = costAnomalyRepository.count();

        anomalyDetectionService.detectAll();
        long secondCount = costAnomalyRepository.count();

        assertThat(firstCount).isGreaterThanOrEqualTo(1);
        // 재실행 시 동일 (usage_date, scope, scope_key) 키는 갱신만 — 중복 누적 없음
        assertThat(secondCount).isEqualTo(firstCount);
    }
}
