package com.tokenledger.budget;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * 예산 소진율 예측 응답 DTO.
 *
 * <p>record 불변 타입. JSON 필드명은 Jackson 기본(camelCase)을 따른다.
 * 예산 메타({@link Budget})와 순수 예측 결과({@link BudgetForecast})를 합쳐 노출한다.
 *
 * @param budgetId            예산 id
 * @param scope               GLOBAL | PROJECT
 * @param projectTag          프로젝트 태그 (GLOBAL 이면 null)
 * @param period              주기 (DAILY | WEEKLY | MONTHLY | YEARLY)
 * @param limitAmount         예산 한도 (USD)
 * @param currency            통화
 * @param accumulatedCost     현재 기간 누적 사용액
 * @param periodStart         기간 시작 (UTC)
 * @param periodEnd           기간 종료 (UTC, exclusive)
 * @param elapsedFraction     기간 경과 비율 (0,1]
 * @param projectedTotal      투영 총액
 * @param projectedRatio      투영 비율 (한도 ≤ 0 이면 null)
 * @param projectedExceedDate 한도 초과 예상일 (이번 기간 내 초과 안 하면 null)
 * @param status              ON_TRACK | AT_RISK | OVER_BUDGET
 */
public record BudgetForecastResponse(
        Long budgetId,
        String scope,
        String projectTag,
        String period,
        BigDecimal limitAmount,
        String currency,
        BigDecimal accumulatedCost,
        OffsetDateTime periodStart,
        OffsetDateTime periodEnd,
        double elapsedFraction,
        BigDecimal projectedTotal,
        Double projectedRatio,
        LocalDate projectedExceedDate,
        BudgetForecast.Status status
) {
    /**
     * 예산 메타 + 예측 결과로부터 응답 DTO 를 생성한다.
     */
    public static BudgetForecastResponse from(Budget budget, BudgetForecast forecast) {
        return new BudgetForecastResponse(
                budget.getId(),
                budget.getScope(),
                budget.getProjectTag(),
                budget.getPeriod(),
                budget.getLimitAmount(),
                budget.getCurrency(),
                forecast.accumulatedCost(),
                forecast.periodStart(),
                forecast.periodEnd(),
                forecast.elapsedFraction(),
                forecast.projectedTotal(),
                forecast.projectedRatio(),
                forecast.projectedExceedDate(),
                forecast.status()
        );
    }
}
