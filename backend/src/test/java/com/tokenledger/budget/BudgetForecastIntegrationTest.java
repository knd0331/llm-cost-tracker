package com.tokenledger.budget;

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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 기능 ① 예산 소진율 예측 통합 테스트.
 *
 * <p>budget + budget_usage 를 실제 Postgres 에 시드하고
 * {@link BudgetForecastService#forecastAllAt} 가 결정적 예측을 산출하는지 검증한다.
 *
 * <p>@SpringBootTest(webEnvironment=NONE) 인 이유: 누적 시드를
 * {@link BudgetUsageJdbcRepository#upsertAndReturnTotal} 로 커밋해야 서비스가 읽을 수 있기 때문.
 * 시각은 고정 OffsetDateTime 리터럴을 주입하여 월 경계/시계 플레이크를 제거한다.
 *
 * <p>이중 모드: TEST_DATASOURCE_URL 있으면 외부 Postgres, 없으면 Testcontainers
 * (BudgetConcurrencyIntegrationTest 와 동일 패턴).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class BudgetForecastIntegrationTest {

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

    // ── 의존성 주입 ───────────────────────────────────────────────────────────
    @Autowired private BudgetRepository budgetRepository;
    @Autowired private BudgetUsageRepository budgetUsageRepository;
    @Autowired private BudgetUsageJdbcRepository budgetUsageJdbcRepository;
    @Autowired private BudgetForecastService budgetForecastService;

    // 고정 기간: UTC 2026-06 (30일), now = 절반 경과(6/16 00:00Z)
    private static final OffsetDateTime PERIOD_START =
            OffsetDateTime.of(2026, 6, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime HALF_NOW =
            OffsetDateTime.of(2026, 6, 16, 0, 0, 0, 0, ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        budgetUsageRepository.deleteAll();
        budgetRepository.deleteAll();
    }

    @Test
    @DisplayName("절반 경과 + 빠른 소진 GLOBAL 예산 → OVER_BUDGET + 투영 ≈ 2배 + 기간 내 초과일")
    void overBudgetGlobal_forecast() {
        // Arrange: 한도 1000, 절반 경과 시점에 750 누적 (투영 1500)
        Budget budget = budgetRepository.save(
                new Budget("GLOBAL", null, "MONTHLY", new BigDecimal("1000.000000"), "USD"));
        budgetUsageJdbcRepository.upsertAndReturnTotal(
                budget.getId(), PERIOD_START, new BigDecimal("750.000000"));

        // Act
        List<BudgetForecastResponse> result = budgetForecastService.forecastAllAt(HALF_NOW);

        // Assert
        assertThat(result).hasSize(1);
        BudgetForecastResponse f = result.get(0);
        assertThat(f.budgetId()).isEqualTo(budget.getId());
        assertThat(f.scope()).isEqualTo("GLOBAL");
        assertThat(f.accumulatedCost()).isEqualByComparingTo("750.000000");
        // 750 / 0.5 = 1500
        assertThat(f.projectedTotal()).isEqualByComparingTo("1500.000000");
        assertThat(f.projectedRatio()).isNotNull();
        assertThat(f.projectedRatio()).isGreaterThanOrEqualTo(1.0);
        assertThat(f.status()).isEqualTo(BudgetForecast.Status.OVER_BUDGET);
        // dailyRate 50/day, daysToLimit 20 → 6/21
        assertThat(f.projectedExceedDate())
                .isEqualTo(java.time.LocalDate.of(2026, 6, 21));
    }

    @Test
    @DisplayName("budget_usage row 없는 예산 → 누적 0 / 투영 0 / ON_TRACK / 초과일 null")
    void noUsageRow_zeroForecast() {
        // Arrange: 누적 row 를 시드하지 않음
        budgetRepository.save(
                new Budget("PROJECT", "alpha", "MONTHLY", new BigDecimal("500.000000"), "USD"));

        // Act
        List<BudgetForecastResponse> result = budgetForecastService.forecastAllAt(HALF_NOW);

        // Assert
        assertThat(result).hasSize(1);
        BudgetForecastResponse f = result.get(0);
        assertThat(f.projectTag()).isEqualTo("alpha");
        assertThat(f.accumulatedCost()).isEqualByComparingTo("0");
        assertThat(f.projectedTotal()).isEqualByComparingTo("0.000000");
        assertThat(f.status()).isEqualTo(BudgetForecast.Status.ON_TRACK);
        assertThat(f.projectedExceedDate()).isNull();
    }
}
