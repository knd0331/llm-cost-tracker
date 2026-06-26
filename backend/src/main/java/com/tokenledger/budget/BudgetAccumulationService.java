package com.tokenledger.budget;

import com.tokenledger.alert.AlertInserter;
import com.tokenledger.alert.AlertRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 예산 누적 & 알림 서비스.
 *
 * <p>역할:
 * <ol>
 *   <li>새로 수집된 UsageEvent 비용을 매칭 예산의 budget_usage 에 원자적으로 누적한다.</li>
 *   <li>누적 후 임계 비율(80% → WARN, 100% → CRITICAL)을 평가하여 알림을 발행한다.</li>
 * </ol>
 *
 * <p>원자성 보장: {@link BudgetUsageJdbcRepository#upsertAndReturnTotal} 가
 * UPSERT … ON CONFLICT … RETURNING 단 1번의 SQL 로 처리하므로
 * read-modify-write 경쟁(lost update)이 발생하지 않는다.
 *
 * <p>정확히-1회 보장: {@link AlertInserter#tryInsert} 가 REQUIRES_NEW 트랜잭션에서
 * Alert UNIQUE(budget_id, period_start, level) 충돌을 무시한다.
 * AlertInserter 를 별도 빈으로 분리한 이유: Spring AOP 자기-호출(self-invocation)에서는
 * 프록시가 개입하지 않아 REQUIRES_NEW 전파가 무시되기 때문이다.
 *
 * <p>기간 경계: 각 예산의 주기({@link BudgetPeriod})에 따라 occurredAt 을 자기 기간 시작(UTC)으로
 * 정규화한다. DAILY/WEEKLY/MONTHLY/YEARLY 가 각자 버킷에 독립적으로 누적된다.
 */
@Service
public class BudgetAccumulationService {

    // 알림 임계 비율 상수
    private static final BigDecimal THRESHOLD_WARN     = new BigDecimal("0.80");
    private static final BigDecimal THRESHOLD_CRITICAL = BigDecimal.ONE;

    // 알림 레벨 상수 (DB 컬럼 값, 테스트에서 참조)
    public static final String LEVEL_WARN     = "WARN";
    public static final String LEVEL_CRITICAL = "CRITICAL";

    private final BudgetRepository          budgetRepository;
    private final BudgetUsageJdbcRepository budgetUsageJdbcRepository;
    private final AlertInserter             alertInserter;

    public BudgetAccumulationService(BudgetRepository budgetRepository,
                                     BudgetUsageJdbcRepository budgetUsageJdbcRepository,
                                     AlertInserter alertInserter) {
        this.budgetRepository          = budgetRepository;
        this.budgetUsageJdbcRepository = budgetUsageJdbcRepository;
        this.alertInserter             = alertInserter;
    }

    /**
     * 새로 수집된 UsageEvent 비용을 매칭 예산에 누적하고 알림을 평가한다.
     *
     * <p>매칭 대상 (주기 무관 — DAILY/WEEKLY/MONTHLY/YEARLY 모두 포함):
     * <ul>
     *   <li>scope=GLOBAL 인 모든 활성 예산</li>
     *   <li>scope=PROJECT 이며 projectTag 가 일치하는 모든 활성 예산</li>
     * </ul>
     *
     * <p>각 예산은 자기 주기에 맞는 기간 시작({@link BudgetPeriod#periodStart})에 독립적으로
     * 누적된다. budget_usage UNIQUE(budget_id, period_start) 가 일반적이므로 동작이 자연스럽다.
     *
     * @param cost       누적할 USD 비용 (DECIMAL, 양수)
     * @param projectTag UsageEvent 의 프로젝트 태그 (null 허용)
     * @param occurredAt UsageEvent 발생 시각 (각 예산 주기별 기간 경계 계산에 사용)
     */
    @Transactional
    public void accumulate(BigDecimal cost, String projectTag, OffsetDateTime occurredAt) {
        List<Budget> matched = findMatchingBudgets(projectTag);
        if (matched.isEmpty()) {
            return;
        }

        for (Budget budget : matched) {
            // 예산 주기별 기간 시작으로 누적 — DAILY/WEEKLY/MONTHLY/YEARLY 각자 버킷
            OffsetDateTime periodStart =
                    BudgetPeriod.fromString(budget.getPeriod()).periodStart(occurredAt);
            // 원자적 UPSERT — 갱신 후 총액 반환
            BigDecimal newTotal = budgetUsageJdbcRepository.upsertAndReturnTotal(
                    budget.getId(), periodStart, cost);
            evaluateAndFireAlerts(budget, periodStart, newTotal);
        }
    }

    // ── 내부 헬퍼 ──────────────────────────────────────────────────────────

    /**
     * occurredAt 을 UTC 기준 해당 <b>월</b> 첫 날 00:00:00Z 로 정규화한다 (MONTHLY 편의 메서드).
     *
     * <p>주기 무관 경계 계산은 {@link BudgetPeriod#periodStart(OffsetDateTime)} 를 사용한다.
     * 이 메서드는 MONTHLY 전용 단축 경로이며 {@code BudgetPeriod.MONTHLY.periodStart(...)} 와 동일하다.
     */
    public static OffsetDateTime toPeriodStart(OffsetDateTime occurredAt) {
        return BudgetPeriod.MONTHLY.periodStart(occurredAt);
    }

    /**
     * projectTag 에 매칭되는 활성 예산을 주기(period) 무관하게 모두 반환한다.
     * GLOBAL 활성 예산 + (projectTag 가 있으면) 해당 PROJECT 활성 예산.
     */
    private List<Budget> findMatchingBudgets(String projectTag) {
        List<Budget> budgets = new ArrayList<>(
                budgetRepository.findByScopeAndProjectTagAndActiveTrue("GLOBAL", null));

        if (projectTag != null) {
            budgets.addAll(
                    budgetRepository.findByScopeAndProjectTagAndActiveTrue("PROJECT", projectTag));
        }

        return budgets;
    }

    /**
     * 누적 비율을 평가하고 임계 초과 시 AlertInserter 를 통해 알림을 발행한다.
     * CRITICAL(≥100%) 과 WARN(≥80%) 은 각각 독립적으로 평가된다.
     */
    private void evaluateAndFireAlerts(Budget budget, OffsetDateTime periodStart,
                                       BigDecimal accumulatedCost) {
        if (budget.getLimitAmount().compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        BigDecimal ratio = accumulatedCost.divide(budget.getLimitAmount(), 10, RoundingMode.HALF_UP);

        if (ratio.compareTo(THRESHOLD_CRITICAL) >= 0) {
            alertInserter.tryInsert(budget, periodStart, LEVEL_CRITICAL);
        }
        if (ratio.compareTo(THRESHOLD_WARN) >= 0) {
            alertInserter.tryInsert(budget, periodStart, LEVEL_WARN);
        }
    }
}
