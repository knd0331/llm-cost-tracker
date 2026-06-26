package com.tokenledger.budget;

import com.tokenledger.alert.Alert;
import com.tokenledger.alert.AlertInserter;
import com.tokenledger.alert.AlertRepository;
import com.tokenledger.pricing.ModelPrice;
import com.tokenledger.pricing.ModelPriceRepository;
import com.tokenledger.usage.UsageEventRequest;
import com.tokenledger.usage.UsageEventRepository;
import com.tokenledger.usage.UsageEventService;
import com.tokenledger.usage.CostCalculator;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * US-4 예산 누적·알림 동시성 통합 테스트.
 *
 * <p>@SpringBootTest(webEnvironment=NONE) 를 사용하는 이유:
 * @DataJpaTest 는 각 테스트를 하나의 트랜잭션으로 래핑하고 롤백한다.
 * 동시성 테스트에서 setUp 이 저장한 데이터가 커밋되지 않으면 워커 스레드가
 * 해당 데이터를 볼 수 없어 UPSERT 가 발생하지 않는다.
 * @SpringBootTest 는 각 작업이 별도 트랜잭션에서 커밋되므로 동시성 검증이 가능하다.
 *
 * <p>검증 항목:
 * <ol>
 *   <li>N 개의 동시 이벤트를 수집해도 accumulated_cost == 정확한 합계 (lost update 없음)</li>
 *   <li>80% 임계 도달 시 WARN 알림 정확히 1건, 100% 도달 시 CRITICAL 알림 정확히 1건</li>
 *   <li>중복 eventId 재수집 시 누적 증가 없음 (멱등성)</li>
 *   <li>예산 CRUD — 생성·조회·수정·삭제(비활성) 동작 검증</li>
 * </ol>
 *
 * <p>이중 모드:
 * <ul>
 *   <li>TEST_DATASOURCE_URL 환경변수 있으면 외부 Postgres 사용 (gradle-in-docker)</li>
 *   <li>없으면 Testcontainers 로컬 컨테이너 자동 시작</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.datasource.hikari.maximum-pool-size=50",
        "spring.datasource.hikari.minimum-idle=5",
        "spring.datasource.hikari.connection-timeout=30000"
})
class BudgetConcurrencyIntegrationTest {

    // ── Testcontainers 이중 모드 설정 ────────────────────────────────────────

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

    // ── Spring 의존성 주입 ────────────────────────────────────────────────────

    @Autowired private BudgetRepository budgetRepository;
    @Autowired private BudgetUsageRepository budgetUsageRepository;
    @Autowired private AlertRepository alertRepository;
    @Autowired private ModelPriceRepository modelPriceRepository;
    @Autowired private UsageEventRepository usageEventRepository;
    @Autowired private UsageEventService usageEventService;
    @Autowired private BudgetService budgetService;

    @BeforeEach
    void setUp() {
        // 테스트 격리: 각 테스트 전 데이터 삭제 (FK 순서 준수)
        alertRepository.deleteAll();
        budgetUsageRepository.deleteAll();
        budgetRepository.deleteAll();
        usageEventRepository.deleteAll();
        modelPriceRepository.deleteAll();
    }

    // ── 테스트 케이스 ────────────────────────────────────────────────────────

    @Test
    @DisplayName("예산 CRUD — 생성·조회·수정·비활성 흐름 검증")
    void budgetCrud_createPatchDeactivate() {
        // 생성
        BudgetRequest req = new BudgetRequest("GLOBAL", null, "MONTHLY",
                new BigDecimal("100.000000"), "USD");
        Budget created = budgetService.create(req);
        assertThat(created.getId()).isNotNull();
        assertThat(created.isActive()).isTrue();

        // 조회
        List<Budget> all = budgetService.findAll();
        assertThat(all).hasSize(1);
        assertThat(all.get(0).getScope()).isEqualTo("GLOBAL");

        // 수정
        Budget patched = budgetService.patch(created.getId(),
                new BudgetPatchRequest(new BigDecimal("200.000000"), null));
        assertThat(patched.getLimitAmount()).isEqualByComparingTo("200.000000");

        // 비활성(소프트 삭제)
        budgetService.deactivate(created.getId());
        assertThat(budgetService.findAll()).isEmpty();
    }

    @Test
    @DisplayName("currentAccumulatedCost — 수집된 비용이 현재 기간 누적으로 노출된다 (게이지=알림 단일 진실원천)")
    void currentAccumulatedCost_reflectsIngestedCost() {
        // Arrange: GLOBAL/MONTHLY 활성 예산. occurred 를 한 번 고정해 읽기/쓰기 기간을 일치시켜
        // 월 경계 플레이크를 제거한다 (accumulatedCostAt 에 동일 시각 주입).
        Budget budget = budgetRepository.save(
                new Budget("GLOBAL", null, "MONTHLY", new BigDecimal("100.000000"), "USD"));
        OffsetDateTime occurred = OffsetDateTime.now().minusHours(1);

        // 신규 예산 — 아직 사용 기록 없음 → 누적 0
        assertThat(budgetService.accumulatedCostAt(budget.getId(), occurred))
                .as("사용 기록이 없으면 누적은 0 이어야 한다")
                .isEqualByComparingTo("0");

        // Act: costOverride $5 이벤트 1건 수집 (occurred 기간)
        BigDecimal cost = new BigDecimal("5.000000");
        usageEventService.ingest(new UsageEventRequest(
                "accum-" + UUID.randomUUID(), "openai", "gpt-4o",
                1000L, 1000L, null, occurred, cost), null);

        // Assert: 알림과 동일한 period_start(occurred 기준)로 누적값이 노출된다
        assertThat(budgetService.accumulatedCostAt(budget.getId(), occurred))
                .as("게이지용 누적값은 수집 비용과 동일해야 한다")
                .isEqualByComparingTo(cost);
    }

    @Test
    @DisplayName("중복 활성 예산 생성 시 DuplicateActiveBudgetException 발생")
    void createBudget_duplicate_throws() {
        BudgetRequest req = new BudgetRequest("GLOBAL", null, "MONTHLY",
                new BigDecimal("100.000000"), "USD");
        budgetService.create(req);

        org.junit.jupiter.api.Assertions.assertThrows(
                DuplicateActiveBudgetException.class,
                () -> budgetService.create(req)
        );
    }

    @Test
    @DisplayName("N 개 동시 이벤트 수집 시 accumulated_cost == 합계, WARN 1건 + CRITICAL 1건")
    void concurrentIngestion_exactlyOnceAlertAndNoLostUpdate() throws Exception {
        // Arrange: 한도 $10.00, 이벤트 당 비용 $1.00, 20개 → 합계 $20.00
        // → 8번째 이벤트 이후 80% 초과(WARN), 10번째 이후 100% 초과(CRITICAL)
        final int EVENT_COUNT = 20;
        final BigDecimal COST_PER_EVENT = new BigDecimal("1.000000");
        final BigDecimal LIMIT = new BigDecimal("10.000000");

        // setUp 에서 커밋된 예산 — 워커 스레드가 볼 수 있다
        Budget budget = budgetRepository.save(
                new Budget("GLOBAL", null, "MONTHLY", LIMIT, "USD"));

        OffsetDateTime occurred = OffsetDateTime.now().minusHours(1);

        // 고유 eventId 목록 생성
        List<String> eventIds = new ArrayList<>();
        for (int i = 0; i < EVENT_COUNT; i++) {
            eventIds.add("concurrent-event-" + UUID.randomUUID());
        }

        // Act: N 스레드 동시 실행 (CountDownLatch 로 최대 경합)
        CountDownLatch ready = new CountDownLatch(EVENT_COUNT);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done  = new CountDownLatch(EVENT_COUNT);
        ExecutorService pool = Executors.newFixedThreadPool(EVENT_COUNT);

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < EVENT_COUNT; i++) {
            final String eventId = eventIds.get(i);
            futures.add(pool.submit(() -> {
                try {
                    ready.countDown();
                    start.await(); // 모든 스레드가 준비될 때까지 대기
                    UsageEventRequest req = new UsageEventRequest(
                            eventId, "openai", "gpt-4o",
                            1000L, 1000L, null, occurred, COST_PER_EVENT);
                    usageEventService.ingest(req, null);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                } finally {
                    done.countDown();
                }
            }));
        }

        ready.await(); // 모든 스레드 준비 완료
        start.countDown(); // 동시 출발
        done.await(); // 모든 스레드 완료
        pool.shutdown();

        // 예외 전파 확인
        for (Future<?> f : futures) {
            f.get();
        }

        // Assert 1: accumulated_cost == EVENT_COUNT * COST_PER_EVENT (lost update 없음)
        BigDecimal expectedTotal = COST_PER_EVENT.multiply(BigDecimal.valueOf(EVENT_COUNT));
        OffsetDateTime periodStart = BudgetAccumulationService.toPeriodStart(occurred);
        java.util.Optional<BudgetUsage> usage =
                budgetUsageRepository.findByBudgetIdAndPeriodStart(budget.getId(), periodStart);
        assertThat(usage).isPresent();
        assertThat(usage.get().getAccumulatedCost())
                .as("lost update 없이 모든 이벤트 비용이 누적되어야 한다")
                .isEqualByComparingTo(expectedTotal);

        // Assert 2: WARN 정확히 1건, CRITICAL 정확히 1건
        List<Alert> alerts = alertRepository.findAllByBudgetIdOrderByFiredAtDesc(budget.getId());
        long warnCount = alerts.stream()
                .filter(a -> BudgetAccumulationService.LEVEL_WARN.equals(a.getLevel()))
                .count();
        long criticalCount = alerts.stream()
                .filter(a -> BudgetAccumulationService.LEVEL_CRITICAL.equals(a.getLevel()))
                .count();
        assertThat(warnCount).as("WARN 알림은 정확히 1건이어야 한다").isEqualTo(1);
        assertThat(criticalCount).as("CRITICAL 알림은 정확히 1건이어야 한다").isEqualTo(1);
    }

    @Test
    @DisplayName("중복 eventId 재수집 시 accumulated_cost 증가 없음 (멱등성)")
    void duplicateEventId_doesNotDoubleAccumulate() {
        // Arrange
        Budget budget = budgetRepository.save(
                new Budget("GLOBAL", null, "MONTHLY", new BigDecimal("100.000000"), "USD"));

        OffsetDateTime occurred = OffsetDateTime.now().minusHours(1);
        String eventId = "idempotent-event-" + UUID.randomUUID();
        BigDecimal costPerEvent = new BigDecimal("10.000000");

        UsageEventRequest req = new UsageEventRequest(
                eventId, "openai", "gpt-4o",
                1000L, 1000L, null, occurred, costPerEvent);

        // Act: 동일 eventId 3회 수집
        usageEventService.ingest(req, null);
        usageEventService.ingest(req, null);
        usageEventService.ingest(req, null);

        // Assert: accumulated_cost == 1회 비용만 반영
        OffsetDateTime periodStart = BudgetAccumulationService.toPeriodStart(occurred);
        java.util.Optional<BudgetUsage> usage =
                budgetUsageRepository.findByBudgetIdAndPeriodStart(budget.getId(), periodStart);
        assertThat(usage).isPresent();
        assertThat(usage.get().getAccumulatedCost())
                .as("중복 수집은 누적에 영향을 주지 않아야 한다")
                .isEqualByComparingTo(costPerEvent);
    }

    @Test
    @DisplayName("unpriced 이벤트는 예산 누적 대상에서 제외된다")
    void unpricedEvent_doesNotAccumulate() {
        // Arrange: 단가 없는 모델 → unpriced=true, cost=0
        Budget budget = budgetRepository.save(
                new Budget("GLOBAL", null, "MONTHLY", new BigDecimal("100.000000"), "USD"));

        OffsetDateTime occurred = OffsetDateTime.now().minusHours(1);
        UsageEventRequest req = new UsageEventRequest(
                "unpriced-" + UUID.randomUUID(), "unknown-provider", "unknown-model",
                1000L, 500L, null, occurred, null); // costOverride=null, 단가 없음

        // Act
        usageEventService.ingest(req, null);

        // Assert: budget_usage 행이 없어야 함
        OffsetDateTime periodStart = BudgetAccumulationService.toPeriodStart(occurred);
        java.util.Optional<BudgetUsage> usage =
                budgetUsageRepository.findByBudgetIdAndPeriodStart(budget.getId(), periodStart);
        assertThat(usage).isEmpty();
    }
}
