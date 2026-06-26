package com.tokenledger.usage;

import com.tokenledger.budget.BudgetAccumulationService;
import com.tokenledger.pricing.ModelPrice;
import com.tokenledger.pricing.ModelPriceRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * US-2 통합 테스트: 사용량 이벤트 수집 + 비용 산정.
 *
 * RepositorySmokeTest 와 동일한 이중 모드 패턴:
 * - TEST_DATASOURCE_URL 환경변수 있으면 외부 Postgres 사용 (gradle-in-docker)
 * - 없으면 Testcontainers 로 자동 시작 (로컬 개발)
 *
 * @Testcontainers 어노테이션을 사용하지 않고 @BeforeAll/@AfterAll 로
 * 컨테이너를 수동 관리한다 — 외부 DB 사용 시 컨테이너 없이도 실행 가능.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(CostCalculator.class)
class UsageEventIngestionTest {

    static PostgreSQLContainer<?> POSTGRES;

    private static boolean isExternalDbConfigured() {
        return System.getenv("TEST_DATASOURCE_URL") != null;
    }

    @BeforeAll
    static void startContainer() {
        // 외부 DB 환경변수가 없을 때만 컨테이너 시작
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
            // 외부 Postgres 사용 (Docker compose DB 또는 CI 환경)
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
    private ModelPriceRepository modelPriceRepository;

    @Autowired
    private CostCalculator costCalculator;

    // US-4 에서 추가된 의존성 — 이 테스트는 예산 누적을 검증하지 않으므로 Mock 사용
    @MockBean
    private BudgetAccumulationService budgetAccumulationService;

    private UsageEventService usageEventService;

    @BeforeEach
    void setUp() {
        usageEventService = new UsageEventService(usageEventRepository, costCalculator,
                budgetAccumulationService);
        // 각 테스트 격리를 위해 기존 데이터 삭제
        usageEventRepository.deleteAll();
        modelPriceRepository.deleteAll();
    }

    @Test
    @DisplayName("동일 eventId 를 N회 전송해도 행이 1개만 존재하고 비용이 중복 계상되지 않아야 한다")
    void idempotency_sameEventIdMultipleTimes_onlyOneRow() {
        // Arrange
        OffsetDateTime occurred = OffsetDateTime.now().minusMinutes(5);
        UsageEventRequest request = new UsageEventRequest(
                "idem-test-001",
                "openai",
                "gpt-4o",
                1000L,
                500L,
                "project-alpha",
                occurred,
                null
        );

        // Act: 동일 요청을 3회 전송
        UsageEventService.IngestResult first  = usageEventService.ingest(request, null);
        UsageEventService.IngestResult second = usageEventService.ingest(request, null);
        UsageEventService.IngestResult third  = usageEventService.ingest(request, null);

        // Assert: 첫 번째만 신규, 나머지는 중복
        assertThat(first.saved()).isTrue();
        assertThat(second.saved()).isFalse();
        assertThat(third.saved()).isFalse();

        // 행 수 확인: 정확히 1개
        long count = usageEventRepository.count();
        assertThat(count).isEqualTo(1L);

        // 세 응답 모두 동일한 id 반환
        assertThat(second.event().getId()).isEqualTo(first.event().getId());
        assertThat(third.event().getId()).isEqualTo(first.event().getId());
    }

    @Test
    @DisplayName("ModelPrice 가 존재하면 비용이 정확하게 산정되어 저장되어야 한다")
    void costCorrectness_priceExists_computedCostMatchesExpected() {
        // Arrange: 단가 시드
        // inputPricePer1K = 0.005000, outputPricePer1K = 0.015000
        // inputTokens=2000, outputTokens=1000
        // 예상 비용 = 2000/1000 * 0.005000 + 1000/1000 * 0.015000
        //           = 0.010000 + 0.015000 = 0.025000
        OffsetDateTime effectiveFrom = OffsetDateTime.now().minusDays(1);
        modelPriceRepository.save(new ModelPrice(
                "openai", "gpt-4o",
                new BigDecimal("0.005000"),
                new BigDecimal("0.015000"),
                "USD",
                effectiveFrom
        ));

        OffsetDateTime occurred = OffsetDateTime.now().minusMinutes(10);
        UsageEventRequest request = new UsageEventRequest(
                "cost-test-001",
                "openai",
                "gpt-4o",
                2000L,
                1000L,
                null,
                occurred,
                null
        );

        // Act
        UsageEventService.IngestResult result = usageEventService.ingest(request, null);

        // Assert
        assertThat(result.saved()).isTrue();
        assertThat(result.event().isUnpriced()).isFalse();
        assertThat(result.event().getCost())
                .isEqualByComparingTo(new BigDecimal("0.025000"));
    }

    @Test
    @DisplayName("단가가 없는 모델은 unpriced=true, cost=0 으로 저장되어야 한다")
    void unpriced_noModelPrice_savedWithUnpricedTrue() {
        // Arrange: 단가 없는 모델 요청
        OffsetDateTime occurred = OffsetDateTime.now().minusMinutes(5);
        UsageEventRequest request = new UsageEventRequest(
                "unpriced-test-001",
                "unknown-provider",
                "unknown-model",
                1000L,
                500L,
                null,
                occurred,
                null
        );

        // Act
        UsageEventService.IngestResult result = usageEventService.ingest(request, null);

        // Assert
        assertThat(result.saved()).isTrue();
        assertThat(result.event().isUnpriced()).isTrue();
        assertThat(result.event().getCost()).isEqualByComparingTo(BigDecimal.ZERO);
    }
}
