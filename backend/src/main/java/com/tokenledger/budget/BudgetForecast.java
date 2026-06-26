package com.tokenledger.budget;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * 예산 소진율 예측(burn-rate forecast) 계산 결과 값객체.
 *
 * <p>{@link BudgetForecastCalculator#compute} 의 결정적(deterministic) 순수 출력이다.
 * 선형 run-rate 로 현재 누적액을 기간 종료 시점까지 투영하여 사전 경고를 가능하게 한다.
 *
 * @param limitAmount         예산 한도 (USD)
 * @param accumulatedCost     현재 기간 누적 사용액
 * @param periodStart         기간 시작 (UTC)
 * @param periodEnd           기간 종료 (UTC, exclusive — 다음 기간 시작 00:00Z)
 * @param elapsedFraction     기간 경과 비율 (0,1] — now ≤ periodStart 면 tiny epsilon
 * @param projectedTotal      기간 종료 시점 투영 총액 (scale 6, HALF_UP)
 * @param projectedRatio      projectedTotal / limit (한도 ≤ 0 이면 null)
 * @param projectedExceedDate 한도 초과 예상일 (UTC, 이번 기간 내 초과하지 않으면 null)
 * @param status              ON_TRACK | AT_RISK | OVER_BUDGET
 */
public record BudgetForecast(
        BigDecimal limitAmount,
        BigDecimal accumulatedCost,
        OffsetDateTime periodStart,
        OffsetDateTime periodEnd,
        double elapsedFraction,
        BigDecimal projectedTotal,
        Double projectedRatio,
        LocalDate projectedExceedDate,
        Status status
) {
    /** 예측 상태 — 알림 임계(0.80 / 1.00)를 그대로 반영한다. */
    public enum Status {
        /** 투영 비율 < 0.80 — 정상 페이스 */
        ON_TRACK,
        /** 투영 비율 ≥ 0.80 (< 1.00) — 위험 */
        AT_RISK,
        /** 투영 비율 ≥ 1.00 — 한도 초과 예상 */
        OVER_BUDGET
    }
}
