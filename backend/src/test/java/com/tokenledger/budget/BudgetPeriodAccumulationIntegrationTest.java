package com.tokenledger.budget;

import com.tokenledger.alert.Alert;
import com.tokenledger.alert.AlertRepository;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 다중 주기(DAILY/WEEKLY/MONTHLY/YEARLY) 예산 누적·매칭·알림·예측 통합 테스트.
 *
 * <p>회귀 검증의 핵심: 기존에는 누적이 MONTHLY 만 매칭하여 비-월간 활성 예산은 항상 0 누적이었다.
 * 이제 4가지 주기 모두 자기 기간 버킷({@link BudgetPeriod#periodStart})에 누적되어야 한다.
 *
 * <p>@SpringBootTest(webEnvironment=NONE) — 누적 시드를 JDBC UPSERT 로 커밋해야 서비스가 읽기 때문.
 * 시각은 고정 OffsetDateTime 리터럴을 주입하여 기간 경계/시계 플레이크를 제거한다.
 *
 * <p>이중 모드: TEST_DATASOURCE_URL 있으면 외부 Postgres, 없으면 Testcontainers.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class BudgetPeriodAccumulationIntegrationTest {

    // ── Testcontainers 이중 모드 ───────────────────────────────────────────────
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
        if (POSTGRES != null) {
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
        } else {
            registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
            registry.add("spring.datasource.username", POSTGRES::getUsername);
            registry.add("spring.datasource.password", POSTGRES::getPassword);
        }
    }

    @Autowired private BudgetRepository budgetRepository;
    @Autowired private BudgetUsageRepository budgetUsageRepository;
    @Autowired private AlertRepository alertRepository;
    @Autowired private BudgetAccumulationService accumulationService;
    @Autowired private BudgetService budgetService;
    @Autowired private BudgetForecastService budgetForecastService;

    // 2026-06-17 12:00Z = 수요일 (그 주 월요일 = 2026-06-15, 그 달 1일 = 2026-06-01, 그 해 = 2026-01-01)
    private static final OffsetDateTime WEDNESDAY =
            OffsetDateTime.of(2026, 6, 17, 12, 0, 0, 0, ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        alertRepository.deleteAll();
        budgetUsageRepository.deleteAll();
        budgetRepository.deleteAll();
    }

    @Test
    @DisplayName("회귀 — DAILY 활성 예산이 매칭되어 오늘 버킷에 누적된다 (이전: 0)")
    void dailyBudget_accumulatesIntoTodayBucket() {
        Budget daily = budgetRepository.save(
                new Budget("GLOBAL", null, "DAILY", new BigDecimal("100.000000"), "USD"));

        accumulationService.accumulate(new BigDecimal("12.000000"), null, WEDNESDAY);

        OffsetDateTime dailyStart = BudgetPeriod.DAILY.periodStart(WEDNESDAY);
        Optional<BudgetUsage> usage = budgetUsageRepository
                .findByBudgetIdAndPeriodStart(daily.getId(), dailyStart);
        assertThat(usage).as("DAILY 예산은 오늘 버킷에 누적되어야 한다").isPresent();
        assertThat(usage.get().getAccumulatedCost()).isEqualByComparingTo("12.000000");
        assertThat(usage.get().getPeriodStart())
                .isEqualTo(OffsetDateTime.of(2026, 6, 17, 0, 0, 0, 0, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("WEEKLY 예산은 이번 주(월요일) 버킷, YEARLY 예산은 올해(1/1) 버킷에 동시 누적된다")
    void weeklyAndYearly_accumulateIntoOwnBuckets() {
        Budget weekly = budgetRepository.save(
                new Budget("GLOBAL", null, "WEEKLY", new BigDecimal("100.000000"), "USD"));
        Budget yearly = budgetRepository.save(
                new Budget("PROJECT", "alpha", "YEARLY", new BigDecimal("1000.000000"), "USD"));

        // projectTag=alpha 이벤트 → GLOBAL/WEEKLY + PROJECT/YEARLY 둘 다 매칭
        accumulationService.accumulate(new BigDecimal("7.000000"), "alpha", WEDNESDAY);

        OffsetDateTime weekStart = BudgetPeriod.WEEKLY.periodStart(WEDNESDAY);
        assertThat(budgetUsageRepository.findByBudgetIdAndPeriodStart(weekly.getId(), weekStart))
                .get()
                .extracting(BudgetUsage::getAccumulatedCost)
                .isEqualTo(new BigDecimal("7.000000"));
        assertThat(weekStart).isEqualTo(OffsetDateTime.of(2026, 6, 15, 0, 0, 0, 0, ZoneOffset.UTC));

        OffsetDateTime yearStart = BudgetPeriod.YEARLY.periodStart(WEDNESDAY);
        assertThat(budgetUsageRepository.findByBudgetIdAndPeriodStart(yearly.getId(), yearStart))
                .get()
                .extracting(BudgetUsage::getAccumulatedCost)
                .isEqualTo(new BigDecimal("7.000000"));
        assertThat(yearStart).isEqualTo(OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("DAILY 예산 100% 초과 시 CRITICAL 알림이 오늘 버킷 period_start 로 발화된다")
    void dailyBudget_overLimit_firesAlertOnDailyBucket() {
        Budget daily = budgetRepository.save(
                new Budget("GLOBAL", null, "DAILY", new BigDecimal("10.000000"), "USD"));

        // 한도 10 초과 → CRITICAL + WARN
        accumulationService.accumulate(new BigDecimal("11.000000"), null, WEDNESDAY);

        OffsetDateTime dailyStart = BudgetPeriod.DAILY.periodStart(WEDNESDAY);
        List<Alert> alerts = alertRepository.findAllByBudgetIdOrderByFiredAtDesc(daily.getId());
        assertThat(alerts).extracting(Alert::getLevel)
                .contains(BudgetAccumulationService.LEVEL_CRITICAL,
                        BudgetAccumulationService.LEVEL_WARN);
        assertThat(alerts).allSatisfy(a ->
                assertThat(a.getPeriodStart()).isEqualTo(dailyStart));
    }

    @Test
    @DisplayName("currentAccumulatedCost — DAILY 예산도 자기 기간 누적값을 반환한다 (이전: 항상 0)")
    void currentAccumulatedCost_dailyBudget_nonZero() {
        Budget daily = budgetRepository.save(
                new Budget("GLOBAL", null, "DAILY", new BigDecimal("100.000000"), "USD"));
        accumulationService.accumulate(new BigDecimal("9.000000"), null, WEDNESDAY);

        assertThat(budgetService.accumulatedCostAt(daily.getId(), WEDNESDAY))
                .as("DAILY 게이지는 오늘 버킷 누적값을 반영해야 한다")
                .isEqualByComparingTo("9.000000");
    }

    @Test
    @DisplayName("forecast — WEEKLY 예산은 7일 윈도우, YEARLY 예산은 365일 윈도우로 투영된다")
    void forecast_respectsBudgetPeriod() {
        // WEEKLY: 한도 100, 절반(3.5일) 경과에 75 누적 → 투영 150 → OVER_BUDGET
        Budget weekly = budgetRepository.save(
                new Budget("GLOBAL", null, "WEEKLY", new BigDecimal("100.000000"), "USD"));
        OffsetDateTime weekStart = BudgetPeriod.WEEKLY.periodStart(WEDNESDAY);
        accumulationServiceUpsert(weekly.getId(), weekStart, new BigDecimal("75.000000"));

        // YEARLY: 한도 10000, 절반 경과에 4500 누적 → 투영 9000 → AT_RISK
        Budget yearly = budgetRepository.save(
                new Budget("PROJECT", "beta", "YEARLY", new BigDecimal("10000.000000"), "USD"));
        OffsetDateTime yearStart = BudgetPeriod.YEARLY.periodStart(WEDNESDAY);
        accumulationServiceUpsert(yearly.getId(), yearStart, new BigDecimal("4500.000000"));

        // WEEKLY now = 주 절반 (월요일 + 3.5일 = 목 12:00Z = 2026-06-18 12:00Z)
        OffsetDateTime weeklyNow = OffsetDateTime.of(2026, 6, 18, 12, 0, 0, 0, ZoneOffset.UTC);
        List<BudgetForecastResponse> atWeeklyHalf = budgetForecastService.forecastAllAt(weeklyNow);

        BudgetForecastResponse weeklyF = atWeeklyHalf.stream()
                .filter(r -> r.budgetId().equals(weekly.getId())).findFirst().orElseThrow();
        assertThat(weeklyF.period()).isEqualTo("WEEKLY");
        assertThat(weeklyF.periodStart()).isEqualTo(weekStart);
        assertThat(weeklyF.elapsedFraction()).isCloseTo(0.5, org.assertj.core.api.Assertions.within(1e-9));
        assertThat(weeklyF.projectedTotal()).isEqualByComparingTo("150.000000");
        assertThat(weeklyF.status()).isEqualTo(BudgetForecast.Status.OVER_BUDGET);

        // YEARLY now = 연 절반 (2026-07-02 12:00Z ≈ 182.5일 경과)
        OffsetDateTime yearlyNow = OffsetDateTime.of(2026, 7, 2, 12, 0, 0, 0, ZoneOffset.UTC);
        List<BudgetForecastResponse> atYearlyHalf = budgetForecastService.forecastAllAt(yearlyNow);
        BudgetForecastResponse yearlyF = atYearlyHalf.stream()
                .filter(r -> r.budgetId().equals(yearly.getId())).findFirst().orElseThrow();
        assertThat(yearlyF.period()).isEqualTo("YEARLY");
        assertThat(yearlyF.periodStart()).isEqualTo(yearStart);
        assertThat(yearlyF.projectedTotal()).isEqualByComparingTo("9000.000000");
        assertThat(yearlyF.status()).isEqualTo(BudgetForecast.Status.AT_RISK);
    }

    @Test
    @DisplayName("동일 scope/project 에 YEARLY 와 MONTHLY 예산이 공존할 수 있다 (period 별 유니크)")
    void monthlyAndYearly_coexistForSameScope() {
        Budget monthly = budgetService.create(
                new BudgetRequest("GLOBAL", null, "MONTHLY", new BigDecimal("100.000000"), "USD"));
        Budget yearly = budgetService.create(
                new BudgetRequest("GLOBAL", null, "YEARLY", new BigDecimal("1000.000000"), "USD"));

        assertThat(monthly.getId()).isNotNull();
        assertThat(yearly.getId()).isNotNull();
        assertThat(budgetService.findAll()).hasSize(2);
    }

    // ── 헬퍼 ──────────────────────────────────────────────────────────────────

    @Autowired private BudgetUsageJdbcRepository budgetUsageJdbcRepository;

    private void accumulationServiceUpsert(Long budgetId, OffsetDateTime periodStart, BigDecimal cost) {
        budgetUsageJdbcRepository.upsertAndReturnTotal(budgetId, periodStart, cost);
    }
}
