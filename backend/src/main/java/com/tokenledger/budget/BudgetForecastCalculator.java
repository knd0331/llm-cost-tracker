package com.tokenledger.budget;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * 예산 소진율 예측(burn-rate forecast) 순수 계산기.
 *
 * <p>상태 없음(stateless) · DB 접근 없음 · {@code now()} 호출 없음.
 * 모든 입력은 인자로 주입되며 동일 입력은 항상 동일 출력을 낸다(결정적).
 * 따라서 단위 테스트가 1차 검증 대상이다.
 *
 * <p>핵심 아이디어: 선형 run-rate 가정.
 * <ul>
 *   <li>경과 비율 = (now − periodStart) / (periodEnd − periodStart), 범위 (0,1]</li>
 *   <li>투영 총액 = 누적 / 경과 비율 (지금 페이스가 기간 끝까지 유지된다고 가정)</li>
 *   <li>알림 임계(0.80 WARN / 1.00 CRITICAL)를 그대로 반영해 상태를 산정한다.</li>
 * </ul>
 */
public final class BudgetForecastCalculator {

    /** projectedTotal / projectedExceedDate 계산 시 BigDecimal scale */
    private static final int SCALE = 6;

    /** AT_RISK 임계 (BudgetAccumulationService THRESHOLD_WARN 과 동일) */
    private static final double THRESHOLD_AT_RISK = 0.80;
    /** OVER_BUDGET 임계 (BudgetAccumulationService THRESHOLD_CRITICAL 과 동일) */
    private static final double THRESHOLD_OVER = 1.00;

    /** now ≤ periodStart 인 경우 0 나눗셈을 막기 위한 미세 양수 경과 비율 */
    private static final double EPSILON_FRACTION = 1e-9;

    private BudgetForecastCalculator() {
    }

    /**
     * 예산 예측을 계산한다.
     *
     * @param limitAmount     예산 한도 (USD, null 불가)
     * @param accumulatedCost 현재 기간 누적 사용액 (null 불가, 음수 아님)
     * @param periodStart     기간 시작 (UTC)
     * @param periodEnd       기간 종료 (UTC, exclusive)
     * @param now             현재 시각 (UTC 권장)
     * @return 결정적 예측 결과
     */
    public static BudgetForecast compute(BigDecimal limitAmount,
                                         BigDecimal accumulatedCost,
                                         OffsetDateTime periodStart,
                                         OffsetDateTime periodEnd,
                                         OffsetDateTime now) {
        // 1) 경과 비율 — now ≤ periodStart 면 epsilon (0 나눗셈 방지)
        double elapsedFraction = computeElapsedFraction(periodStart, periodEnd, now);
        boolean projectable = elapsedFraction > EPSILON_FRACTION;

        // 2) 투영 총액 — 투영 불가(경과 거의 0)면 누적액 그대로
        BigDecimal projectedTotal = projectable
                ? accumulatedCost.divide(BigDecimal.valueOf(elapsedFraction), SCALE, RoundingMode.HALF_UP)
                : accumulatedCost.setScale(SCALE, RoundingMode.HALF_UP);

        // 3) 투영 비율 — 한도 ≤ 0 이면 null
        boolean hasLimit = limitAmount != null && limitAmount.compareTo(BigDecimal.ZERO) > 0;
        Double projectedRatio = hasLimit
                ? projectedTotal.divide(limitAmount, 10, RoundingMode.HALF_UP).doubleValue()
                : null;

        // 4) 상태 — 알림 임계 미러링
        BudgetForecast.Status status = resolveStatus(projectedRatio);

        // 5) 초과 예상일 — 누적>0 이고 투영>한도 일 때만
        LocalDate projectedExceedDate = computeExceedDate(
                limitAmount, accumulatedCost, projectedTotal, periodStart, periodEnd, now,
                hasLimit, projectable);

        return new BudgetForecast(
                limitAmount,
                accumulatedCost,
                periodStart,
                periodEnd,
                elapsedFraction,
                projectedTotal,
                projectedRatio,
                projectedExceedDate,
                status
        );
    }

    // ── 내부 헬퍼 ──────────────────────────────────────────────────────────

    /**
     * 경과 비율 = (now − periodStart) / (periodEnd − periodStart), 범위 (0,1].
     * now ≤ periodStart → epsilon (투영 불가 신호). now ≥ periodEnd → 1.0 으로 클램프.
     */
    private static double computeElapsedFraction(OffsetDateTime periodStart,
                                                 OffsetDateTime periodEnd,
                                                 OffsetDateTime now) {
        long totalSeconds = Duration.between(periodStart, periodEnd).getSeconds();
        if (totalSeconds <= 0) {
            return 1.0; // 비정상 기간 — 전부 경과한 것으로 간주
        }
        long elapsedSeconds = Duration.between(periodStart, now).getSeconds();
        if (elapsedSeconds <= 0) {
            return EPSILON_FRACTION; // 아직 기간 시작 전/직후 — 투영 불가
        }
        double fraction = (double) elapsedSeconds / (double) totalSeconds;
        return Math.min(fraction, 1.0);
    }

    /** 투영 비율 → 상태. ratio null(한도 없음) 이면 ON_TRACK. */
    private static BudgetForecast.Status resolveStatus(Double projectedRatio) {
        if (projectedRatio == null) {
            return BudgetForecast.Status.ON_TRACK;
        }
        if (projectedRatio >= THRESHOLD_OVER) {
            return BudgetForecast.Status.OVER_BUDGET;
        }
        if (projectedRatio >= THRESHOLD_AT_RISK) {
            return BudgetForecast.Status.AT_RISK;
        }
        return BudgetForecast.Status.ON_TRACK;
    }

    /**
     * 한도 초과 예상일(UTC).
     *
     * <p>조건: 한도 존재 · 누적>0 · 투영>한도 일 때만 계산한다.
     * <ul>
     *   <li>dailyRate = 누적 / 경과일수</li>
     *   <li>daysToLimit = 한도 / dailyRate</li>
     *   <li>exceedDate = periodStart(날짜) + daysToLimit</li>
     * </ul>
     * exceedDate 가 periodEnd 이후면 이번 기간엔 초과하지 않으므로 null.
     * 이미 한도 초과(누적 ≥ 한도)면 과거 날짜가 나오며 그대로 반환한다.
     */
    private static LocalDate computeExceedDate(BigDecimal limitAmount,
                                               BigDecimal accumulatedCost,
                                               BigDecimal projectedTotal,
                                               OffsetDateTime periodStart,
                                               OffsetDateTime periodEnd,
                                               OffsetDateTime now,
                                               boolean hasLimit,
                                               boolean projectable) {
        if (!hasLimit || !projectable) {
            return null;
        }
        if (accumulatedCost.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        if (projectedTotal.compareTo(limitAmount) <= 0) {
            return null; // 이번 기간 내 초과하지 않을 전망
        }

        // 경과일수(소수) — now − periodStart 를 일 단위로
        double elapsedDays = (double) Duration.between(periodStart, now).getSeconds()
                / Duration.ofDays(1).getSeconds();
        if (elapsedDays <= 0) {
            return null;
        }

        // dailyRate = 누적 / 경과일수 ; daysToLimit = 한도 / dailyRate
        BigDecimal dailyRate = accumulatedCost.divide(
                BigDecimal.valueOf(elapsedDays), SCALE, RoundingMode.HALF_UP);
        if (dailyRate.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        BigDecimal daysToLimit = limitAmount.divide(dailyRate, SCALE, RoundingMode.HALF_UP);

        // exceedDate = periodStart(UTC 날짜) + daysToLimit (소수일은 초로 환산해 가산)
        long secondsToLimit = daysToLimit
                .multiply(BigDecimal.valueOf(Duration.ofDays(1).getSeconds()))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();
        OffsetDateTime exceedInstant = periodStart.plusSeconds(secondsToLimit);
        LocalDate exceedDate = exceedInstant.withOffsetSameInstant(ZoneOffset.UTC).toLocalDate();

        // periodEnd 이후면 이번 기간엔 초과 안 함 → null
        LocalDate periodEndDate = periodEnd.withOffsetSameInstant(ZoneOffset.UTC).toLocalDate();
        if (exceedDate.isAfter(periodEndDate)) {
            return null;
        }
        return exceedDate;
    }
}
