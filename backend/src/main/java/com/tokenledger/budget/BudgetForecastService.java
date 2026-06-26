package com.tokenledger.budget;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 예산 소진율 예측 서비스.
 *
 * <p>모든 활성 예산에 대해 각 예산의 주기(DAILY/WEEKLY/MONTHLY/YEARLY) 기준 burn-rate 예측을 산출한다.
 * 누적·알림과 동일한 진실원천을 쓰기 위해:
 * <ul>
 *   <li>기간 경계는 {@link BudgetPeriod#periodStart}/{@link BudgetPeriod#periodEnd} 를 재사용한다.</li>
 *   <li>누적액은 {@code budget_usage(budgetId, periodStart)} row 를 그대로 읽는다 (없으면 0).</li>
 * </ul>
 * 순수 계산은 {@link BudgetForecastCalculator} 에 위임한다(결정적, 테스트 용이).
 */
@Service
public class BudgetForecastService {

    private final BudgetRepository budgetRepository;
    private final BudgetUsageRepository budgetUsageRepository;

    public BudgetForecastService(BudgetRepository budgetRepository,
                                 BudgetUsageRepository budgetUsageRepository) {
        this.budgetRepository = budgetRepository;
        this.budgetUsageRepository = budgetUsageRepository;
    }

    /**
     * 모든 활성 예산의 현재 기간 예측 목록을 반환한다.
     */
    @Transactional(readOnly = true)
    public List<BudgetForecastResponse> forecastAll() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return forecastAllAt(now);
    }

    /**
     * 지정 시각 기준으로 예측한다.
     * 시각을 주입 가능하게 분리하여 {@link #forecastAll()} 을 결정적으로 테스트한다.
     */
    @Transactional(readOnly = true)
    public List<BudgetForecastResponse> forecastAllAt(OffsetDateTime now) {
        return budgetRepository.findAllByActiveTrue().stream()
                .map(budget -> toForecast(budget, now))
                .toList();
    }

    // ── 내부 헬퍼 ──────────────────────────────────────────────────────────

    private BudgetForecastResponse toForecast(Budget budget, OffsetDateTime now) {
        // 예산 주기별 기간 경계 — 누적·알림과 동일한 진실원천(BudgetPeriod)
        BudgetPeriod period = BudgetPeriod.fromString(budget.getPeriod());
        OffsetDateTime periodStart = period.periodStart(now);
        OffsetDateTime periodEnd = period.periodEnd(periodStart);

        BigDecimal accumulated = budgetUsageRepository
                .findByBudgetIdAndPeriodStart(budget.getId(), periodStart)
                .map(BudgetUsage::getAccumulatedCost)
                .orElse(BigDecimal.ZERO);

        BudgetForecast forecast = BudgetForecastCalculator.compute(
                budget.getLimitAmount(), accumulated, periodStart, periodEnd, now);

        return BudgetForecastResponse.from(budget, forecast);
    }
}
