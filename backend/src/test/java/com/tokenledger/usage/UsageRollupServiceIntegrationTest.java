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
 * 기능 ③ 통합 테스트: 일별 사용량 사전계산(rollup) 전체 재계산.
 *
 * <p>이중 모드 패턴 (US-1/2/3 과 동일):
 * - TEST_DATASOURCE_URL 환경변수 있으면 외부 Postgres 사용 (gradle-in-docker)
 * - 없으면 Testcontainers 로 자동 시작 (로컬 개발)
 *
 * <p>시드 데이터(usage_event): 2개 일자 × 2개 모델 + NULL project_tag 행 + NULL api_key_id 행 +
 * unpriced=true 행 1건. recomputeAll() 후 raw GROUP BY (utc_date, project_tag, model, api_key_id)
 * 와 일치해야 하며, total_cost 는 unpriced 행 비용을 제외하고 토큰/카운트는 전체 행을 포함해야 한다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(UsageRollupService.class)
class UsageRollupServiceIntegrationTest {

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
    private UsageDailyRollupRepository rollupRepository;

    @Autowired
    private UsageRollupService rollupService;

    // 시드 이벤트 occurred_at (UTC). 10:00 UTC 이므로 UTC 날짜는 시각과 동일 일자다.
    private static final OffsetDateTime JAN10_UTC =
            OffsetDateTime.of(2025, 1, 10, 10, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime JAN11_UTC =
            OffsetDateTime.of(2025, 1, 11, 10, 0, 0, 0, ZoneOffset.UTC);
    private static final LocalDate JAN10 = LocalDate.of(2025, 1, 10);
    private static final LocalDate JAN11 = LocalDate.of(2025, 1, 11);

    @BeforeEach
    void seedData() {
        usageEventRepository.deleteAll();

        // (Jan-10, project-alpha, gpt-4o, key=null) 가격 있음
        usageEventRepository.save(new UsageEvent(
                "roll-001", "openai", "gpt-4o",
                1000L, 500L, new BigDecimal("0.015000"), false,
                "project-alpha", JAN10_UTC, null));

        // (Jan-10, project-alpha, gpt-4o, key=null) unpriced=true → cost 제외, 토큰/카운트 포함
        usageEventRepository.save(new UsageEvent(
                "roll-002", "openai", "gpt-4o",
                2000L, 800L, BigDecimal.ZERO, true,
                "project-alpha", JAN10_UTC, null));

        // (Jan-11, project-alpha, gpt-4o, key=null) 가격 있음 — 다른 일자 버킷
        usageEventRepository.save(new UsageEvent(
                "roll-003", "openai", "gpt-4o",
                500L, 200L, new BigDecimal("0.005000"), false,
                "project-alpha", JAN11_UTC, null));

        // (Jan-10, project-beta, claude-3-5-sonnet, key=null) 다른 모델 버킷
        usageEventRepository.save(new UsageEvent(
                "roll-004", "anthropic", "claude-3-5-sonnet",
                3000L, 1200L, new BigDecimal("0.027000"), false,
                "project-beta", JAN10_UTC, null));

        // (Jan-10, project_tag=NULL, gpt-4o, key=null) NULL project_tag 행 2건 → 단일 버킷으로 collapse
        usageEventRepository.save(new UsageEvent(
                "roll-005", "openai", "gpt-4o",
                100L, 50L, new BigDecimal("0.001000"), false,
                null, JAN10_UTC, null));
        usageEventRepository.save(new UsageEvent(
                "roll-006", "openai", "gpt-4o",
                300L, 150L, new BigDecimal("0.003000"), false,
                null, JAN10_UTC, null));
    }

    @Test
    @DisplayName("recomputeAll: rollup 행이 raw GROUP BY 와 일치하고 unpriced 비용은 total_cost 에서 제외된다")
    void recomputeAll_matchesRawGroupBy_excludesUnpricedCost() {
        int inserted = rollupService.recomputeAll();

        List<UsageDailyRollup> rows =
                rollupRepository.findByUsageDateBetweenOrderByUsageDateAsc(JAN10, JAN11);

        // 버킷: (Jan-10, alpha, gpt-4o) / (Jan-10, beta, claude) / (Jan-10, NULL, gpt-4o)
        //       / (Jan-11, alpha, gpt-4o) = 4개 (roll-001+roll-002 는 같은 버킷이므로 병합)
        assertThat(inserted).isEqualTo(4);
        assertThat(rows).hasSize(4);

        // (Jan-10, alpha, gpt-4o): roll-001(0.015 priced) + roll-002(unpriced)
        UsageDailyRollup jan10AlphaGpt = rows.stream()
                .filter(r -> JAN10.equals(r.getUsageDate())
                        && "project-alpha".equals(r.getProjectTag())
                        && "gpt-4o".equals(r.getModel()))
                .findFirst().orElseThrow();
        // total_cost 는 unpriced(roll-002) 제외 → 0.015 만
        assertThat(jan10AlphaGpt.getTotalCost()).isEqualByComparingTo(new BigDecimal("0.015000"));
        // 토큰/카운트는 unpriced 포함 전체 행: input 1000+2000=3000, output 500+800=1300, count 2
        assertThat(jan10AlphaGpt.getTotalInput()).isEqualTo(3000L);
        assertThat(jan10AlphaGpt.getTotalOutput()).isEqualTo(1300L);
        assertThat(jan10AlphaGpt.getEventCount()).isEqualTo(2L);

        // (Jan-10, beta, claude): roll-004 만
        UsageDailyRollup jan10BetaClaude = rows.stream()
                .filter(r -> JAN10.equals(r.getUsageDate())
                        && "project-beta".equals(r.getProjectTag())
                        && "claude-3-5-sonnet".equals(r.getModel()))
                .findFirst().orElseThrow();
        assertThat(jan10BetaClaude.getTotalCost()).isEqualByComparingTo(new BigDecimal("0.027000"));
        assertThat(jan10BetaClaude.getEventCount()).isEqualTo(1L);

        // (Jan-11, alpha, gpt-4o): roll-003 만 — 별도 일자 버킷
        UsageDailyRollup jan11AlphaGpt = rows.stream()
                .filter(r -> JAN11.equals(r.getUsageDate())
                        && "project-alpha".equals(r.getProjectTag()))
                .findFirst().orElseThrow();
        assertThat(jan11AlphaGpt.getTotalCost()).isEqualByComparingTo(new BigDecimal("0.005000"));
        assertThat(jan11AlphaGpt.getEventCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("recomputeAll: NULL project_tag 와 NULL api_key_id 행은 각각 단일 버킷으로 collapse 된다")
    void recomputeAll_nullDimensions_collapsedIntoSingleBucket() {
        rollupService.recomputeAll();

        List<UsageDailyRollup> rows =
                rollupRepository.findByUsageDateBetweenOrderByUsageDateAsc(JAN10, JAN11);

        // NULL project_tag 버킷: roll-005 + roll-006 (둘 다 Jan-10, gpt-4o, key=null) → 1개로 collapse
        List<UsageDailyRollup> untaggedRows = rows.stream()
                .filter(r -> r.getProjectTag() == null)
                .toList();
        assertThat(untaggedRows).hasSize(1);
        UsageDailyRollup untagged = untaggedRows.get(0);
        assertThat(untagged.getProjectTag()).isNull();
        // cost 0.001 + 0.003 = 0.004, input 100+300=400, count 2 (NULLS NOT DISTINCT 로 병합 증명)
        assertThat(untagged.getTotalCost()).isEqualByComparingTo(new BigDecimal("0.004000"));
        assertThat(untagged.getTotalInput()).isEqualTo(400L);
        assertThat(untagged.getEventCount()).isEqualTo(2L);

        // 모든 시드 행의 api_key_id 가 NULL 이므로 모든 rollup 행의 api_key_id 도 NULL 이어야 한다
        assertThat(rows).allMatch(r -> r.getApiKeyId() == null);
    }

    @Test
    @DisplayName("recomputeAll: 두 번 호출해도 행 수·합계가 동일하다 (멱등 — DELETE+INSERT / NULLS NOT DISTINCT)")
    void recomputeAll_isIdempotent() {
        int firstInserted = rollupService.recomputeAll();
        List<UsageDailyRollup> firstRows =
                rollupRepository.findByUsageDateBetweenOrderByUsageDateAsc(JAN10, JAN11);

        int secondInserted = rollupService.recomputeAll();
        List<UsageDailyRollup> secondRows =
                rollupRepository.findByUsageDateBetweenOrderByUsageDateAsc(JAN10, JAN11);

        // 행 수 동일 — 중복 누적 없음
        assertThat(secondInserted).isEqualTo(firstInserted);
        assertThat(secondRows).hasSameSizeAs(firstRows);

        // 전체 total_cost 합계 동일
        BigDecimal firstTotal = firstRows.stream()
                .map(UsageDailyRollup::getTotalCost)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal secondTotal = secondRows.stream()
                .map(UsageDailyRollup::getTotalCost)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        // priced 합계: 0.015 + 0.005 + 0.027 + 0.001 + 0.003 = 0.051 (unpriced roll-002 제외)
        assertThat(firstTotal).isEqualByComparingTo(new BigDecimal("0.051000"));
        assertThat(secondTotal).isEqualByComparingTo(firstTotal);
    }
}
