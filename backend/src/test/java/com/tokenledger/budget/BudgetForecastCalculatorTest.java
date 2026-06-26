package com.tokenledger.budget;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * {@link BudgetForecastCalculator} 순수 단위 테스트.
 *
 * <p>결정성 보장: 모든 시각은 고정 OffsetDateTime 리터럴이며 절대 now() 를 호출하지 않는다.
 * 기준 기간은 2026-06-01T00:00:00Z ~ 2026-07-01T00:00:00Z (UTC 6월, 30일).
 */
class BudgetForecastCalculatorTest {

    // UTC 6월 기간 경계 (30일)
    private static final OffsetDateTime PERIOD_START =
            OffsetDateTime.of(2026, 6, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime PERIOD_END =
            OffsetDateTime.of(2026, 7, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    // 기간의 정확히 절반 (15일 경과 = 6월 16일 00:00Z)
    private static final OffsetDateTime HALF_NOW =
            OffsetDateTime.of(2026, 6, 16, 0, 0, 0, 0, ZoneOffset.UTC);

    @Test
    @DisplayName("절반 경과 + 누적 X → projectedTotal ≈ 2X, elapsedFraction 0.5")
    void halfElapsed_projectsDouble() {
        BigDecimal limit = new BigDecimal("1000");
        BigDecimal accumulated = new BigDecimal("250");

        BudgetForecast f = BudgetForecastCalculator.compute(
                limit, accumulated, PERIOD_START, PERIOD_END, HALF_NOW);

        assertThat(f.elapsedFraction()).isCloseTo(0.5, within(1e-9));
        // 250 / 0.5 = 500
        assertThat(f.projectedTotal()).isEqualByComparingTo("500.000000");
        // 500 / 1000 = 0.5
        assertThat(f.projectedRatio()).isCloseTo(0.5, within(1e-9));
        assertThat(f.status()).isEqualTo(BudgetForecast.Status.ON_TRACK);
        // projectedTotal(500) <= limit(1000) → 초과일 없음
        assertThat(f.projectedExceedDate()).isNull();
    }

    @Test
    @DisplayName("절반 경과 + 빠른 소진 → OVER_BUDGET + 초과일 (periodStart, periodEnd] 내")
    void overBudget_returnsExceedDateWithinPeriod() {
        BigDecimal limit = new BigDecimal("1000");
        // 절반 경과에 750 누적 → projected 1500 (> limit) → OVER_BUDGET
        BigDecimal accumulated = new BigDecimal("750");

        BudgetForecast f = BudgetForecastCalculator.compute(
                limit, accumulated, PERIOD_START, PERIOD_END, HALF_NOW);

        // 750 / 0.5 = 1500
        assertThat(f.projectedTotal()).isEqualByComparingTo("1500.000000");
        assertThat(f.projectedRatio()).isCloseTo(1.5, within(1e-9));
        assertThat(f.status()).isEqualTo(BudgetForecast.Status.OVER_BUDGET);

        // dailyRate = 750 / 15일 = 50/day; daysToLimit = 1000/50 = 20일
        // exceedDate = periodStart + 20일 = 2026-06-21
        assertThat(f.projectedExceedDate()).isEqualTo(LocalDate.of(2026, 6, 21));
        // (periodStart, periodEnd] 범위 안
        assertThat(f.projectedExceedDate()).isAfter(LocalDate.of(2026, 5, 31));
        assertThat(f.projectedExceedDate()).isBeforeOrEqualTo(LocalDate.of(2026, 7, 1));
    }

    @Test
    @DisplayName("0.8 미만 → ON_TRACK + 초과일 null")
    void underWarnThreshold_onTrackNullExceedDate() {
        BigDecimal limit = new BigDecimal("1000");
        // 절반 경과에 300 → projected 600 → ratio 0.6 < 0.8
        BigDecimal accumulated = new BigDecimal("300");

        BudgetForecast f = BudgetForecastCalculator.compute(
                limit, accumulated, PERIOD_START, PERIOD_END, HALF_NOW);

        assertThat(f.projectedTotal()).isEqualByComparingTo("600.000000");
        assertThat(f.projectedRatio()).isCloseTo(0.6, within(1e-9));
        assertThat(f.status()).isEqualTo(BudgetForecast.Status.ON_TRACK);
        assertThat(f.projectedExceedDate()).isNull();
    }

    @Test
    @DisplayName("0.8 이상 1.0 미만 → AT_RISK")
    void atRiskThreshold_atRisk() {
        BigDecimal limit = new BigDecimal("1000");
        // 절반 경과에 450 → projected 900 → ratio 0.9 ∈ [0.8, 1.0)
        BigDecimal accumulated = new BigDecimal("450");

        BudgetForecast f = BudgetForecastCalculator.compute(
                limit, accumulated, PERIOD_START, PERIOD_END, HALF_NOW);

        assertThat(f.projectedTotal()).isEqualByComparingTo("900.000000");
        assertThat(f.projectedRatio()).isCloseTo(0.9, within(1e-9));
        assertThat(f.status()).isEqualTo(BudgetForecast.Status.AT_RISK);
        // projected(900) <= limit(1000) → 이번 기간엔 초과 안 함 → null
        assertThat(f.projectedExceedDate()).isNull();
    }

    @Test
    @DisplayName("누적 0 → projectedTotal 0 / ON_TRACK / 초과일 null")
    void zeroAccumulated_zeroProjection() {
        BigDecimal limit = new BigDecimal("1000");

        BudgetForecast f = BudgetForecastCalculator.compute(
                limit, BigDecimal.ZERO, PERIOD_START, PERIOD_END, HALF_NOW);

        assertThat(f.projectedTotal()).isEqualByComparingTo("0.000000");
        assertThat(f.projectedRatio()).isCloseTo(0.0, within(1e-9));
        assertThat(f.status()).isEqualTo(BudgetForecast.Status.ON_TRACK);
        assertThat(f.projectedExceedDate()).isNull();
    }

    @Test
    @DisplayName("now == periodStart 가드 → 0 나눗셈 없이 projectedTotal = accumulated")
    void nowEqualsPeriodStart_noDivideByZero() {
        BigDecimal limit = new BigDecimal("1000");
        BigDecimal accumulated = new BigDecimal("100");

        // now == periodStart → elapsedFraction 은 tiny epsilon, 투영 불가 → projectedTotal = accumulated
        BudgetForecast f = BudgetForecastCalculator.compute(
                limit, accumulated, PERIOD_START, PERIOD_END, PERIOD_START);

        assertThat(f.elapsedFraction()).isGreaterThan(0.0);
        assertThat(f.projectedTotal()).isEqualByComparingTo("100.000000");
        // ratio = 100/1000 = 0.1 → ON_TRACK
        assertThat(f.status()).isEqualTo(BudgetForecast.Status.ON_TRACK);
        // 투영 불가 상태에서는 초과일 계산하지 않음
        assertThat(f.projectedExceedDate()).isNull();
    }

    @Test
    @DisplayName("now < periodStart 가드 → 0 나눗셈 없이 projectedTotal = accumulated")
    void nowBeforePeriodStart_noDivideByZero() {
        BigDecimal limit = new BigDecimal("1000");
        BigDecimal accumulated = new BigDecimal("50");
        OffsetDateTime before = OffsetDateTime.of(2026, 5, 30, 0, 0, 0, 0, ZoneOffset.UTC);

        BudgetForecast f = BudgetForecastCalculator.compute(
                limit, accumulated, PERIOD_START, PERIOD_END, before);

        assertThat(f.elapsedFraction()).isGreaterThan(0.0);
        assertThat(f.projectedTotal()).isEqualByComparingTo("50.000000");
        assertThat(f.projectedExceedDate()).isNull();
    }

    @Test
    @DisplayName("한도 0 이하 → projectedRatio null, status ON_TRACK")
    void zeroLimit_nullRatio() {
        BudgetForecast f = BudgetForecastCalculator.compute(
                BigDecimal.ZERO, new BigDecimal("100"), PERIOD_START, PERIOD_END, HALF_NOW);

        assertThat(f.projectedRatio()).isNull();
        assertThat(f.status()).isEqualTo(BudgetForecast.Status.ON_TRACK);
        assertThat(f.projectedExceedDate()).isNull();
    }

    @Test
    @DisplayName("이미 한도 초과(accumulated ≥ limit) → 초과일은 과거지만 그대로 반환")
    void alreadyOverLimit_pastExceedDateReturned() {
        BigDecimal limit = new BigDecimal("1000");
        // 절반 경과에 이미 1200 누적 (한도 초과)
        BigDecimal accumulated = new BigDecimal("1200");

        BudgetForecast f = BudgetForecastCalculator.compute(
                limit, accumulated, PERIOD_START, PERIOD_END, HALF_NOW);

        assertThat(f.status()).isEqualTo(BudgetForecast.Status.OVER_BUDGET);
        // dailyRate = 1200/15 = 80/day; daysToLimit = 1000/80 = 12.5일
        // exceedDate = periodStart + 12.5일 → 2026-06-13 (과거, now=6/16 이전)
        assertThat(f.projectedExceedDate()).isNotNull();
        assertThat(f.projectedExceedDate()).isBeforeOrEqualTo(LocalDate.of(2026, 6, 16));
    }

    // ── 비-월간(WEEKLY / YEARLY) 윈도우에서도 동일 run-rate 모델이 성립 ──────────

    @Test
    @DisplayName("WEEKLY 윈도우 — 7일 중 절반(3.5일) 경과 + 빠른 소진 → OVER_BUDGET + 기간 내 초과일")
    void weeklyWindow_overBudget() {
        // 주간 기간: 2026-06-15(월) 00:00Z ~ 2026-06-22(월) 00:00Z (7일)
        OffsetDateTime weekStart = OffsetDateTime.of(2026, 6, 15, 0, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime weekEnd = OffsetDateTime.of(2026, 6, 22, 0, 0, 0, 0, ZoneOffset.UTC);
        // 절반(3.5일=6/18 12:00Z) 경과 시점에 75 누적 (한도 100)
        OffsetDateTime halfWeek = OffsetDateTime.of(2026, 6, 18, 12, 0, 0, 0, ZoneOffset.UTC);
        BigDecimal limit = new BigDecimal("100");
        BigDecimal accumulated = new BigDecimal("75");

        BudgetForecast f = BudgetForecastCalculator.compute(
                limit, accumulated, weekStart, weekEnd, halfWeek);

        assertThat(f.elapsedFraction()).isCloseTo(0.5, within(1e-9));
        // 75 / 0.5 = 150 (> limit 100) → OVER_BUDGET
        assertThat(f.projectedTotal()).isEqualByComparingTo("150.000000");
        assertThat(f.projectedRatio()).isCloseTo(1.5, within(1e-9));
        assertThat(f.status()).isEqualTo(BudgetForecast.Status.OVER_BUDGET);
        // dailyRate = 75/3.5 ≈ 21.428571/day; daysToLimit = 100/21.428571 ≈ 4.666일
        // exceedDate = weekStart + 4.666일 → 2026-06-19 (기간 내)
        assertThat(f.projectedExceedDate()).isEqualTo(LocalDate.of(2026, 6, 19));
        assertThat(f.projectedExceedDate()).isBeforeOrEqualTo(LocalDate.of(2026, 6, 22));
    }

    @Test
    @DisplayName("YEARLY 윈도우 — 365일 중 절반 경과 + AT_RISK 임계")
    void yearlyWindow_atRisk() {
        // 연간 기간: 2026-01-01 ~ 2027-01-01 (365일, 평년)
        OffsetDateTime yearStart = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime yearEnd = OffsetDateTime.of(2027, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        // 절반(182.5일=2026-07-02 12:00Z) 경과 시점에 4500 누적 (한도 10000)
        OffsetDateTime halfYear = OffsetDateTime.of(2026, 7, 2, 12, 0, 0, 0, ZoneOffset.UTC);
        BigDecimal limit = new BigDecimal("10000");
        BigDecimal accumulated = new BigDecimal("4500");

        BudgetForecast f = BudgetForecastCalculator.compute(
                limit, accumulated, yearStart, yearEnd, halfYear);

        assertThat(f.elapsedFraction()).isCloseTo(0.5, within(1e-6));
        // 4500 / 0.5 = 9000 → ratio 0.9 ∈ [0.8, 1.0) → AT_RISK
        assertThat(f.projectedTotal()).isEqualByComparingTo("9000.000000");
        assertThat(f.projectedRatio()).isCloseTo(0.9, within(1e-3));
        assertThat(f.status()).isEqualTo(BudgetForecast.Status.AT_RISK);
        // projected(9000) <= limit(10000) → 이번 기간엔 초과 안 함 → null
        assertThat(f.projectedExceedDate()).isNull();
    }
}
