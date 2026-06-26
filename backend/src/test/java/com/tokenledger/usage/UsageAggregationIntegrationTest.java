package com.tokenledger.usage;

import com.tokenledger.auth.ApiKey;
import com.tokenledger.auth.ApiKeyRepository;
import com.tokenledger.auth.AppUser;
import com.tokenledger.auth.AppUserRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import com.tokenledger.budget.BudgetAccumulationService;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * US-3 통합 테스트: 집계 조회 API + 페이지네이션 이벤트 목록.
 *
 * <p>이중 모드 패턴 (US-1/US-2와 동일):
 * - TEST_DATASOURCE_URL 환경변수 있으면 외부 Postgres 사용 (gradle-in-docker)
 * - 없으면 Testcontainers 로 자동 시작 (로컬 개발)
 *
 * <p>시드 데이터:
 * - project-alpha / gpt-4o: 2025-01-10 UTC (KST 01-11) — 가격 있음
 * - project-alpha / gpt-4o: 2025-01-10 UTC (KST 01-11) — 가격 없음 (unpriced)
 * - project-alpha / gpt-4o: 2025-01-11 UTC (KST 01-12) — 가격 있음
 * - project-beta  / claude-3-5-sonnet: 2025-01-10 UTC (KST 01-11) — 가격 있음
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({UsageAggregationQueryService.class, CostCalculator.class})
class UsageAggregationIntegrationTest {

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
    private UsageAggregationQueryService aggregationQueryService;

    // 키/사용자 귀속(US-④) 테스트용 — ApiKey/AppUser 시드 및 수집 경로 검증
    @Autowired
    private ApiKeyRepository apiKeyRepository;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private CostCalculator costCalculator;

    // 수집 경로에서 예산 누적은 이 테스트의 검증 대상이 아니므로 Mock 으로 대체한다.
    @MockBean
    private BudgetAccumulationService budgetAccumulationService;

    // 시드 이벤트 occurred_at 값 (UTC 기준)
    // KST(+09:00)로 보면: Jan-10 15:00 UTC = Jan-11 00:00 KST (자정 경계선)
    private static final OffsetDateTime JAN10_UTC =
            OffsetDateTime.of(2025, 1, 10, 10, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime JAN11_UTC =
            OffsetDateTime.of(2025, 1, 11, 10, 0, 0, 0, ZoneOffset.UTC);

    @BeforeEach
    void seedData() {
        // usage_event → api_key → app_user 순서로 삭제 (FK 의존성 역순)
        usageEventRepository.deleteAll();
        apiKeyRepository.deleteAll();
        appUserRepository.deleteAll();

        // event-1: project-alpha, gpt-4o, Jan-10 UTC, 가격 있음
        usageEventRepository.save(new UsageEvent(
                "evt-001", "openai", "gpt-4o",
                1000L, 500L,
                new BigDecimal("0.015000"), false,
                "project-alpha", JAN10_UTC, null
        ));

        // event-2: project-alpha, gpt-4o, Jan-10 UTC, 가격 없음 (unpriced)
        usageEventRepository.save(new UsageEvent(
                "evt-002", "openai", "gpt-4o",
                2000L, 800L,
                BigDecimal.ZERO, true,
                "project-alpha", JAN10_UTC, null
        ));

        // event-3: project-alpha, gpt-4o, Jan-11 UTC, 가격 있음
        usageEventRepository.save(new UsageEvent(
                "evt-003", "openai", "gpt-4o",
                500L, 200L,
                new BigDecimal("0.005000"), false,
                "project-alpha", JAN11_UTC, null
        ));

        // event-4: project-beta, claude-3-5-sonnet, Jan-10 UTC, 가격 있음
        usageEventRepository.save(new UsageEvent(
                "evt-004", "anthropic", "claude-3-5-sonnet",
                3000L, 1200L,
                new BigDecimal("0.027000"), false,
                "project-beta", JAN10_UTC, null
        ));
    }

    // ────────────────────────────────────────────────────────────────────────
    // groupBy=model 집계 테스트
    // ────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("groupBy=model: 모델별 totalCost는 unpriced 이벤트를 제외한 합계여야 한다")
    void aggregateByModel_excludesUnpricedFromCost() {
        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to, UsageAggregationGroupBy.model, null, "Asia/Seoul");

        // gpt-4o 행 확인
        UsageAggregationRow gpt4o = rows.stream()
                .filter(r -> "gpt-4o".equals(r.key()))
                .findFirst()
                .orElseThrow();

        // totalCost: evt-001(0.015000) + evt-003(0.005000) = 0.020000 (evt-002 unpriced 제외)
        assertThat(gpt4o.totalCost()).isEqualByComparingTo(new BigDecimal("0.020000"));

        // eventCount: evt-001 + evt-002 + evt-003 = 3 (unpriced 포함)
        assertThat(gpt4o.eventCount()).isEqualTo(3L);

        // inputTokens: 1000 + 2000 + 500 = 3500 (unpriced 포함)
        assertThat(gpt4o.inputTokens()).isEqualTo(3500L);

        // unpricedCount: evt-002 = 1
        assertThat(gpt4o.unpricedCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("groupBy=model: claude-3-5-sonnet totalCost는 가격 있는 이벤트만 합산한다")
    void aggregateByModel_claudeSonnetCostCorrect() {
        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to, UsageAggregationGroupBy.model, null, "Asia/Seoul");

        UsageAggregationRow sonnet = rows.stream()
                .filter(r -> "claude-3-5-sonnet".equals(r.key()))
                .findFirst()
                .orElseThrow();

        assertThat(sonnet.totalCost()).isEqualByComparingTo(new BigDecimal("0.027000"));
        assertThat(sonnet.eventCount()).isEqualTo(1L);
        assertThat(sonnet.unpricedCount()).isEqualTo(0L);
    }

    // ────────────────────────────────────────────────────────────────────────
    // groupBy=project 집계 테스트
    // ────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("groupBy=project: project-alpha와 project-beta가 각각 집계된다")
    void aggregateByProject_twoProjects() {
        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to, UsageAggregationGroupBy.project, null, "Asia/Seoul");

        assertThat(rows).hasSize(2);

        UsageAggregationRow alpha = rows.stream()
                .filter(r -> "project-alpha".equals(r.key()))
                .findFirst()
                .orElseThrow();

        // project-alpha totalCost: evt-001(0.015) + evt-003(0.005) = 0.020 (evt-002 unpriced 제외)
        assertThat(alpha.totalCost()).isEqualByComparingTo(new BigDecimal("0.020000"));
        assertThat(alpha.eventCount()).isEqualTo(3L);
    }

    @Test
    @DisplayName("groupBy=project: project 필터 적용 시 해당 프로젝트만 반환된다")
    void aggregateByProject_withProjectFilter() {
        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to, UsageAggregationGroupBy.project, "project-beta", "Asia/Seoul");

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).key()).isEqualTo("project-beta");
        assertThat(rows.get(0).totalCost()).isEqualByComparingTo(new BigDecimal("0.027000"));
    }

    // ────────────────────────────────────────────────────────────────────────
    // groupBy=day 집계 테스트 (timezone 버킷팅 포함)
    // ────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("groupBy=day: UTC 기준으로는 Jan-10 / Jan-11 두 버킷이 나온다")
    void aggregateByDay_utcTimezone() {
        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to, UsageAggregationGroupBy.day, null, "UTC");

        // JAN10_UTC(10:00) → UTC 날짜 2025-01-10
        // JAN11_UTC(10:00) → UTC 날짜 2025-01-11
        assertThat(rows).hasSize(2);

        UsageAggregationRow jan10 = rows.stream()
                .filter(r -> "2025-01-10".equals(r.key()))
                .findFirst()
                .orElseThrow();

        // Jan-10 UTC: evt-001(0.015) + evt-004(0.027) = 0.042 (evt-002 unpriced 제외)
        assertThat(jan10.totalCost()).isEqualByComparingTo(new BigDecimal("0.042000"));
        // eventCount: evt-001 + evt-002 + evt-004 = 3
        assertThat(jan10.eventCount()).isEqualTo(3L);
    }

    @Test
    @DisplayName("groupBy=day: Asia/Seoul timezone 기준 일자 버킷팅이 UTC와 다를 수 있다")
    void aggregateByDay_seoulTimezone() {
        // JAN10_UTC = 2025-01-10 10:00 UTC = 2025-01-10 19:00 KST → KST 날짜 Jan-10
        // JAN11_UTC = 2025-01-11 10:00 UTC = 2025-01-11 19:00 KST → KST 날짜 Jan-11
        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to, UsageAggregationGroupBy.day, null, "Asia/Seoul");

        // KST 기준에서도 두 날짜 버킷이 나와야 한다
        assertThat(rows).hasSize(2);

        // KST 2025-01-10 버킷: evt-001, evt-002, evt-004 (모두 JAN10_UTC = KST Jan-10 19시)
        UsageAggregationRow jan10Kst = rows.stream()
                .filter(r -> "2025-01-10".equals(r.key()))
                .findFirst()
                .orElseThrow();

        // totalCost: evt-001(0.015) + evt-004(0.027) = 0.042 (evt-002 unpriced 제외)
        assertThat(jan10Kst.totalCost()).isEqualByComparingTo(new BigDecimal("0.042000"));
        assertThat(jan10Kst.eventCount()).isEqualTo(3L);
        assertThat(jan10Kst.unpricedCount()).isEqualTo(1L);
    }

    // ────────────────────────────────────────────────────────────────────────
    // 시간 버킷(week / month) 집계 테스트
    // ────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("groupBy=week: 같은 ISO 주(월요일 시작)의 이벤트는 하나의 주 버킷으로 묶인다")
    void aggregateByWeek_groupsEventsIntoIsoWeek() {
        // 시드: JAN10(금)·JAN11(토) 은 모두 2025-01-06(월) 시작 주에 속한다.
        // 다른 주 이벤트 추가: 2025-01-13(월) → 자체 주 버킷(2025-01-13) 시작.
        OffsetDateTime jan13Utc = OffsetDateTime.of(2025, 1, 13, 10, 0, 0, 0, ZoneOffset.UTC);
        usageEventRepository.save(new UsageEvent(
                "evt-week", "openai", "gpt-4o",
                100L, 50L,
                new BigDecimal("0.002000"), false,
                "project-alpha", jan13Utc, null
        ));

        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = jan13Utc.plusHours(1);

        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to,
                List.of(UsageAggregationGroupBy.week),
                null, null, "UTC");

        // 두 개의 주 버킷: 2025-01-06(JAN10·JAN11 묶임) / 2025-01-13(evt-week)
        assertThat(rows).hasSize(2);

        // 주 시작일은 월요일이어야 한다
        UsageAggregationRow week1 = rows.stream()
                .filter(r -> "2025-01-06".equals(r.date()))
                .findFirst().orElseThrow();
        // 주 버킷 2025-01-06: evt-001(0.015) + evt-003(0.005) + evt-004(0.027) = 0.047 (evt-002 unpriced 제외)
        assertThat(week1.totalCost()).isEqualByComparingTo(new BigDecimal("0.047000"));
        // eventCount: evt-001 + evt-002 + evt-003 + evt-004 = 4
        assertThat(week1.eventCount()).isEqualTo(4L);
        // key 는 date 슬롯과 동일
        assertThat(week1.key()).isEqualTo("2025-01-06");

        UsageAggregationRow week2 = rows.stream()
                .filter(r -> "2025-01-13".equals(r.date()))
                .findFirst().orElseThrow();
        assertThat(week2.totalCost()).isEqualByComparingTo(new BigDecimal("0.002000"));
        assertThat(week2.eventCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("groupBy=month: 같은 달의 이벤트는 1일 시작 버킷으로 묶인다")
    void aggregateByMonth_groupsEventsIntoMonth() {
        // 시드 이벤트는 모두 2025-01 → 2025-01-01 버킷. 다른 달 이벤트 추가: 2025-02-15.
        OffsetDateTime feb15Utc = OffsetDateTime.of(2025, 2, 15, 10, 0, 0, 0, ZoneOffset.UTC);
        usageEventRepository.save(new UsageEvent(
                "evt-month", "openai", "gpt-4o",
                100L, 50L,
                new BigDecimal("0.003000"), false,
                "project-alpha", feb15Utc, null
        ));

        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = feb15Utc.plusHours(1);

        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to,
                List.of(UsageAggregationGroupBy.month),
                null, null, "UTC");

        // 두 개의 월 버킷: 2025-01-01 / 2025-02-01
        assertThat(rows).hasSize(2);

        UsageAggregationRow jan = rows.stream()
                .filter(r -> "2025-01-01".equals(r.date()))
                .findFirst().orElseThrow();
        // 2025-01 버킷: evt-001(0.015) + evt-003(0.005) + evt-004(0.027) = 0.047 (evt-002 unpriced 제외)
        assertThat(jan.totalCost()).isEqualByComparingTo(new BigDecimal("0.047000"));
        assertThat(jan.eventCount()).isEqualTo(4L);
        assertThat(jan.key()).isEqualTo("2025-01-01");

        UsageAggregationRow feb = rows.stream()
                .filter(r -> "2025-02-01".equals(r.date()))
                .findFirst().orElseThrow();
        assertThat(feb.totalCost()).isEqualByComparingTo(new BigDecimal("0.003000"));
        assertThat(feb.eventCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("groupBy=week,model: 주×모델 조합별로 분해 집계되고 date 는 주 시작일이다")
    void aggregateByWeekAndModel_splitsPerWeekPerModel() {
        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to,
                List.of(UsageAggregationGroupBy.week, UsageAggregationGroupBy.model),
                null, null, "UTC");

        // 주 2025-01-06 안에서 (gpt-4o) / (claude) 두 조합
        assertThat(rows).hasSize(2);

        UsageAggregationRow weekGpt = rows.stream()
                .filter(r -> "2025-01-06".equals(r.date()) && "gpt-4o".equals(r.model()))
                .findFirst().orElseThrow();
        // gpt-4o: evt-001(0.015) + evt-002(unpriced) + evt-003(0.005) → cost 0.020, count 3
        assertThat(weekGpt.totalCost()).isEqualByComparingTo(new BigDecimal("0.020000"));
        assertThat(weekGpt.eventCount()).isEqualTo(3L);
        assertThat(weekGpt.key()).isEqualTo("2025-01-06|gpt-4o");

        UsageAggregationRow weekClaude = rows.stream()
                .filter(r -> "2025-01-06".equals(r.date()) && "claude-3-5-sonnet".equals(r.model()))
                .findFirst().orElseThrow();
        assertThat(weekClaude.totalCost()).isEqualByComparingTo(new BigDecimal("0.027000"));
        assertThat(weekClaude.eventCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("groupBy=day,week 처럼 시간 버킷 2개는 InvalidParam(400) 으로 거부된다")
    void aggregate_twoTimeBuckets_rejected() {
        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        assertThatThrownBy(() -> aggregationQueryService.aggregate(
                from, to,
                List.of(UsageAggregationGroupBy.day, UsageAggregationGroupBy.week),
                null, null, "UTC"))
                .isInstanceOf(UsageAggregationInvalidParamException.class);
    }

    // ────────────────────────────────────────────────────────────────────────
    // 페이지네이션 테스트
    // ────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("GET /usage-events: occurred_at DESC 정렬, 페이지 크기 2로 첫 페이지가 반환된다")
    void listEvents_pagination() {
        PageRequest pageRequest = PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "occurredAt"));

        // 필터 없이 전체 조회 (findAll + Pageable)
        Page<UsageEvent> page = usageEventRepository.findAll(pageRequest);

        // 전체 4개 이벤트, 페이지 크기 2 → 2페이지
        assertThat(page.getTotalElements()).isEqualTo(4L);
        assertThat(page.getTotalPages()).isEqualTo(2);
        assertThat(page.getContent()).hasSize(2);

        // 첫 번째 항목은 가장 늦은 occurred_at (Jan-11) 이어야 한다
        assertThat(page.getContent().get(0).getOccurredAt()).isAfterOrEqualTo(
                page.getContent().get(1).getOccurredAt());
    }

    @Test
    @DisplayName("GET /usage-events: 두 번째 페이지에 나머지 이벤트가 반환된다")
    void listEvents_secondPage() {
        PageRequest pageRequest = PageRequest.of(1, 2, Sort.by(Sort.Direction.DESC, "occurredAt"));

        Page<UsageEvent> page = usageEventRepository.findAll(pageRequest);

        assertThat(page.getContent()).hasSize(2);
        assertThat(page.isLast()).isTrue();
    }

    @Test
    @DisplayName("GET /usage-events: project 필터가 적용된다")
    void listEvents_projectFilter() {
        PageRequest pageRequest = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "occurredAt"));

        Page<UsageEvent> page = usageEventRepository.findByProjectTag("project-beta", pageRequest);

        assertThat(page.getTotalElements()).isEqualTo(1L);
        assertThat(page.getContent().get(0).getProjectTag()).isEqualTo("project-beta");
    }

    // ────────────────────────────────────────────────────────────────────────
    // 기간 범위 경계 테스트
    // ────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("기간 범위 밖 이벤트는 집계에 포함되지 않는다")
    void aggregateByModel_rangeFilter() {
        // Jan-11 이후만 조회 → evt-003(gpt-4o Jan-11) 만 포함
        OffsetDateTime from = JAN11_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to, UsageAggregationGroupBy.model, null, "UTC");

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).key()).isEqualTo("gpt-4o");
        assertThat(rows.get(0).totalCost()).isEqualByComparingTo(new BigDecimal("0.005000"));
        assertThat(rows.get(0).eventCount()).isEqualTo(1L);
    }

    // ────────────────────────────────────────────────────────────────────────
    // 다차원 집계 테스트 (groupBy 조합)
    // ────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("groupBy=day,model: 일자×모델 조합별로 분해 집계된다")
    void aggregate_dayAndModel_splitsPerDayPerModel() {
        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to,
                List.of(UsageAggregationGroupBy.day, UsageAggregationGroupBy.model),
                null, null, "UTC");

        // (Jan-10, gpt-4o) / (Jan-10, claude) / (Jan-11, gpt-4o) = 3 조합
        assertThat(rows).hasSize(3);

        UsageAggregationRow jan10Gpt = rows.stream()
                .filter(r -> "2025-01-10".equals(r.date()) && "gpt-4o".equals(r.model()))
                .findFirst().orElseThrow();
        // evt-001(0.015 priced) + evt-002(unpriced) → cost 0.015, count 2, unpriced 1
        assertThat(jan10Gpt.totalCost()).isEqualByComparingTo(new BigDecimal("0.015000"));
        assertThat(jan10Gpt.eventCount()).isEqualTo(2L);
        assertThat(jan10Gpt.unpricedCount()).isEqualTo(1L);
        assertThat(jan10Gpt.project()).isNull();
        // 합성 key 는 선택 차원 값을 '|' 로 결합
        assertThat(jan10Gpt.key()).isEqualTo("2025-01-10|gpt-4o");

        UsageAggregationRow jan10Claude = rows.stream()
                .filter(r -> "2025-01-10".equals(r.date()) && "claude-3-5-sonnet".equals(r.model()))
                .findFirst().orElseThrow();
        assertThat(jan10Claude.totalCost()).isEqualByComparingTo(new BigDecimal("0.027000"));
        assertThat(jan10Claude.eventCount()).isEqualTo(1L);

        UsageAggregationRow jan11Gpt = rows.stream()
                .filter(r -> "2025-01-11".equals(r.date()) && "gpt-4o".equals(r.model()))
                .findFirst().orElseThrow();
        assertThat(jan11Gpt.totalCost()).isEqualByComparingTo(new BigDecimal("0.005000"));
        assertThat(jan11Gpt.eventCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("groupBy=project,model: 프로젝트×모델 조합별로 집계되고 date 는 null 이다")
    void aggregate_projectAndModel_splits() {
        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to,
                List.of(UsageAggregationGroupBy.project, UsageAggregationGroupBy.model),
                null, null, "UTC");

        // (alpha, gpt-4o) / (beta, claude) = 2 조합
        assertThat(rows).hasSize(2);

        UsageAggregationRow alphaGpt = rows.stream()
                .filter(r -> "project-alpha".equals(r.project()) && "gpt-4o".equals(r.model()))
                .findFirst().orElseThrow();
        // alpha/gpt-4o: evt-001(0.015) + evt-002(unpriced) + evt-003(0.005) → cost 0.020, count 3
        assertThat(alphaGpt.totalCost()).isEqualByComparingTo(new BigDecimal("0.020000"));
        assertThat(alphaGpt.eventCount()).isEqualTo(3L);
        assertThat(alphaGpt.unpricedCount()).isEqualTo(1L);
        assertThat(alphaGpt.date()).isNull();
        assertThat(alphaGpt.key()).isEqualTo("project-alpha|gpt-4o");

        UsageAggregationRow betaClaude = rows.stream()
                .filter(r -> "project-beta".equals(r.project()) && "claude-3-5-sonnet".equals(r.model()))
                .findFirst().orElseThrow();
        assertThat(betaClaude.totalCost()).isEqualByComparingTo(new BigDecimal("0.027000"));
        assertThat(betaClaude.eventCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("model 필터: 지정한 모델의 이벤트만 집계에 포함된다")
    void aggregate_withModelFilter_restrictsRows() {
        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        // groupBy=day, model=claude-3-5-sonnet → evt-004(Jan-10) 만 매칭
        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to,
                List.of(UsageAggregationGroupBy.day),
                null, "claude-3-5-sonnet", "UTC");

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).date()).isEqualTo("2025-01-10");
        assertThat(rows.get(0).totalCost()).isEqualByComparingTo(new BigDecimal("0.027000"));
        assertThat(rows.get(0).eventCount()).isEqualTo(1L);
        // day 차원만 선택했으므로 model 슬롯은 null
        assertThat(rows.get(0).model()).isNull();
    }

    @Test
    @DisplayName("groupBy=project: 태그 없는 이벤트는 '(untagged)' 라벨로 집계된다")
    void aggregate_untaggedProject_labeledUntagged() {
        // 태그 없는 이벤트 추가 (이 테스트 한정 — @BeforeEach 가 매번 재시드하므로 격리됨)
        usageEventRepository.save(new UsageEvent(
                "evt-005", "openai", "gpt-4o",
                100L, 50L,
                new BigDecimal("0.001000"), false,
                null, JAN10_UTC, null
        ));

        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to, UsageAggregationGroupBy.project, null, "UTC");

        // alpha / beta / (untagged) = 3 그룹
        assertThat(rows).hasSize(3);

        UsageAggregationRow untagged = rows.stream()
                .filter(r -> "(untagged)".equals(r.key()))
                .findFirst().orElseThrow();
        assertThat(untagged.project()).isEqualTo("(untagged)");
        assertThat(untagged.totalCost()).isEqualByComparingTo(new BigDecimal("0.001000"));
        assertThat(untagged.eventCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("project='(untagged)' 필터는 태그 없는(NULL) 이벤트만 집계한다 (드릴다운)")
    void aggregate_untaggedFilter_matchesNullProjectTag() {
        // 태그 없는 이벤트 1건 추가
        usageEventRepository.save(new UsageEvent(
                "evt-untag", "openai", "gpt-4o",
                100L, 50L,
                new BigDecimal("0.001000"), false,
                null, JAN10_UTC, null
        ));

        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        // 센티넬 '(untagged)' + day,model → 태그 없는 이벤트만
        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to,
                List.of(UsageAggregationGroupBy.day, UsageAggregationGroupBy.model),
                "(untagged)", null, "UTC");

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).date()).isEqualTo("2025-01-10");
        assertThat(rows.get(0).model()).isEqualTo("gpt-4o");
        assertThat(rows.get(0).totalCost()).isEqualByComparingTo(new BigDecimal("0.001000"));

        // 대칭성: 일반 프로젝트 필터는 untagged 를 제외한다
        List<UsageAggregationRow> alphaRows = aggregationQueryService.aggregate(
                from, to,
                List.of(UsageAggregationGroupBy.project),
                "project-alpha", null, "UTC");
        assertThat(alphaRows).hasSize(1);
        assertThat(alphaRows.get(0).project()).isEqualTo("project-alpha");
    }

    // ────────────────────────────────────────────────────────────────────────
    // 키/사용자 귀속(US-④): 수집 시 api_key_id 기록 + apiKey/user 차원 집계
    // ────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("groupBy=apiKey: 수집 경로가 api_key_id 를 기록하고 키별로 비용이 집계된다")
    void aggregateByApiKey_ingestionRecordsApiKeyId_andSumsCost() {
        // Arrange: 사용자 1명 + API 키 1개 시드 후 단가 시드
        AppUser owner = appUserRepository.save(
                new AppUser("owner@tokenledger.local", "hash", "ADMIN"));
        ApiKey key = apiKeyRepository.save(new ApiKey(owner, "key-A", "hash-A"));

        // 단가 시드 없이 costOverride 로 결정적 비용 부여 (CostCalculator 의존 제거)
        UsageEventService ingestService = new UsageEventService(
                usageEventRepository, costCalculator, budgetAccumulationService);

        OffsetDateTime occurred = JAN10_UTC;
        // 수집 경로(POST /usage-events 가 호출하는 서비스 시그니처)로 두 건 수집
        ingestService.ingest(new UsageEventRequest(
                "key-evt-1", "openai", "gpt-4o", 1000L, 500L,
                "project-alpha", occurred, new BigDecimal("0.010000")), key.getId());
        ingestService.ingest(new UsageEventRequest(
                "key-evt-2", "openai", "gpt-4o", 2000L, 1000L,
                "project-alpha", occurred, new BigDecimal("0.020000")), key.getId());

        // 저장된 행에 api_key_id 가 기록되었는지 직접 확인 (수집 와이어링 증명)
        UsageEvent saved = usageEventRepository.findByEventId("key-evt-1").orElseThrow();
        assertThat(saved.getApiKeyId()).isEqualTo(key.getId());

        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        // Act: apiKey 차원 집계
        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to, UsageAggregationGroupBy.apiKey, null, "UTC");

        // Assert: 시드한 키 id 로 키된 행 1개, 비용 합계 0.010 + 0.020 = 0.030
        UsageAggregationRow keyRow = rows.stream()
                .filter(r -> String.valueOf(key.getId()).equals(r.apiKey()))
                .findFirst().orElseThrow();
        assertThat(keyRow.totalCost()).isEqualByComparingTo(new BigDecimal("0.030000"));
        assertThat(keyRow.eventCount()).isEqualTo(2L);
        assertThat(keyRow.key()).isEqualTo(String.valueOf(key.getId()));
        // apiKey 차원만 선택했으므로 user 슬롯은 null
        assertThat(keyRow.user()).isNull();
    }

    @Test
    @DisplayName("groupBy=user: api_key.user_id 조인으로 소유 사용자별 비용이 집계된다")
    void aggregateByUser_joinsApiKeyUserId() {
        // Arrange: 사용자 2명 + 각자 키 1개, usage_event 에 키별 귀속 부여
        AppUser userA = appUserRepository.save(
                new AppUser("user-a@tokenledger.local", "hash", "ADMIN"));
        AppUser userB = appUserRepository.save(
                new AppUser("user-b@tokenledger.local", "hash", "VIEWER"));
        ApiKey keyA = apiKeyRepository.save(new ApiKey(userA, "key-A", "hash-A"));
        ApiKey keyB = apiKeyRepository.save(new ApiKey(userB, "key-B", "hash-B"));

        // userA: 0.010 + 0.005, userB: 0.027
        usageEventRepository.save(new UsageEvent(
                "user-evt-1", "openai", "gpt-4o", 1000L, 500L,
                new BigDecimal("0.010000"), false, "project-alpha", JAN10_UTC, keyA.getId()));
        usageEventRepository.save(new UsageEvent(
                "user-evt-2", "openai", "gpt-4o", 500L, 200L,
                new BigDecimal("0.005000"), false, "project-alpha", JAN11_UTC, keyA.getId()));
        usageEventRepository.save(new UsageEvent(
                "user-evt-3", "anthropic", "claude-3-5-sonnet", 3000L, 1200L,
                new BigDecimal("0.027000"), false, "project-beta", JAN10_UTC, keyB.getId()));

        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        // Act: user 차원 집계 (조인 경로)
        List<UsageAggregationRow> rows = aggregationQueryService.aggregate(
                from, to, UsageAggregationGroupBy.user, null, "UTC");

        // Assert: userA 행 — 0.010 + 0.005 = 0.015, userB 행 — 0.027
        UsageAggregationRow rowA = rows.stream()
                .filter(r -> String.valueOf(userA.getId()).equals(r.user()))
                .findFirst().orElseThrow();
        assertThat(rowA.totalCost()).isEqualByComparingTo(new BigDecimal("0.015000"));
        assertThat(rowA.eventCount()).isEqualTo(2L);
        assertThat(rowA.key()).isEqualTo(String.valueOf(userA.getId()));

        UsageAggregationRow rowB = rows.stream()
                .filter(r -> String.valueOf(userB.getId()).equals(r.user()))
                .findFirst().orElseThrow();
        assertThat(rowB.totalCost()).isEqualByComparingTo(new BigDecimal("0.027000"));
        assertThat(rowB.eventCount()).isEqualTo(1L);
        // user 차원만 선택했으므로 apiKey 슬롯은 null
        assertThat(rowB.apiKey()).isNull();
    }

    // ────────────────────────────────────────────────────────────────────────
    // 파라미터 검증 (서비스 계층) — 잘못된 tz / 역전된 기간
    // ────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("알 수 없는 timezone 은 InvalidParam(400) 으로 거부된다")
    void aggregate_invalidTimezone_rejected() {
        OffsetDateTime from = JAN10_UTC.minusSeconds(1);
        OffsetDateTime to = JAN11_UTC.plusHours(1);

        assertThatThrownBy(() -> aggregationQueryService.aggregate(
                from, to, UsageAggregationGroupBy.day, null, "Mars/Phobos"))
                .isInstanceOf(UsageAggregationInvalidParamException.class);
    }

    @Test
    @DisplayName("from 이 to 보다 이후이면 InvalidParam(400) 으로 거부된다")
    void aggregate_fromAfterTo_rejected() {
        OffsetDateTime from = JAN11_UTC.plusHours(2);
        OffsetDateTime to = JAN10_UTC;

        assertThatThrownBy(() -> aggregationQueryService.aggregate(
                from, to,
                List.of(UsageAggregationGroupBy.day),
                null, null, "Asia/Seoul"))
                .isInstanceOf(UsageAggregationInvalidParamException.class);
    }
}
