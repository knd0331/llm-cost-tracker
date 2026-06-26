package com.tokenledger.budget;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;

/**
 * 예산 주기 — 기간 경계 계산의 단일 진실원천(single source of truth).
 *
 * <p>누적({@link BudgetAccumulationService}) · 예측({@link BudgetForecastService}) ·
 * 게이지({@link BudgetService}) · 알림 발화 period_start 가 모두 이 enum 을 통해
 * 동일한 기간 경계를 계산하므로 4가지 주기가 일관되게 동작한다.
 *
 * <p>모든 경계는 UTC 기준이며 입력 시각은 UTC 로 정규화된 뒤 절단(truncate)된다.
 * <ul>
 *   <li>DAILY  — 오늘 00:00:00Z</li>
 *   <li>WEEKLY — 그 주 월요일 00:00:00Z (Postgres {@code date_trunc('week')} 와 동일, ISO 주)</li>
 *   <li>MONTHLY— 그 달 1일 00:00:00Z</li>
 *   <li>YEARLY — 그 해 1월 1일 00:00:00Z</li>
 * </ul>
 */
public enum BudgetPeriod {

    DAILY,
    WEEKLY,
    MONTHLY,
    YEARLY;

    /**
     * 저장된 문자열(예: budget.period 컬럼)을 enum 으로 매핑한다 (대소문자 무시).
     *
     * @throws IllegalArgumentException 4가지 주기에 해당하지 않으면
     */
    public static BudgetPeriod fromString(String period) {
        if (period == null) {
            throw new IllegalArgumentException("Unknown budget period: null");
        }
        try {
            return BudgetPeriod.valueOf(period.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unknown budget period: " + period, ex);
        }
    }

    /**
     * 주어진 시각이 속한 기간의 시작 경계(UTC)를 반환한다.
     * 입력은 UTC 로 변환된 뒤 주기별 경계로 절단된다.
     */
    public OffsetDateTime periodStart(OffsetDateTime at) {
        OffsetDateTime utc = at.withOffsetSameInstant(ZoneOffset.UTC);
        OffsetDateTime startOfDay = utc.truncatedTo(ChronoUnit.DAYS);
        return switch (this) {
            case DAILY   -> startOfDay;
            case WEEKLY  -> startOfDay.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTHLY -> startOfDay.withDayOfMonth(1);
            case YEARLY  -> startOfDay.withDayOfYear(1);
        };
    }

    /**
     * 기간 종료 경계(UTC, exclusive)를 반환한다.
     * periodStart 는 반드시 {@link #periodStart(OffsetDateTime)} 결과여야 한다.
     */
    public OffsetDateTime periodEnd(OffsetDateTime periodStart) {
        return switch (this) {
            case DAILY   -> periodStart.plusDays(1);
            case WEEKLY  -> periodStart.plusWeeks(1);
            case MONTHLY -> periodStart.plusMonths(1);
            case YEARLY  -> periodStart.plusYears(1);
        };
    }

    /**
     * 기간 전체 길이를 일(day) 단위로 반환한다.
     * <ul>
     *   <li>DAILY=1, WEEKLY=7 (고정)</li>
     *   <li>MONTHLY=해당 달 일수(28~31, 윤년 2월=29)</li>
     *   <li>YEARLY=해당 해 일수(평년 365, 윤년 366)</li>
     * </ul>
     * MONTHLY/YEARLY 는 가변 길이이므로 periodStart 가 속한 실제 기간으로 계산한다.
     */
    public int periodLengthDays(OffsetDateTime periodStart) {
        return (int) Duration.between(periodStart, periodEnd(periodStart)).toDays();
    }
}
