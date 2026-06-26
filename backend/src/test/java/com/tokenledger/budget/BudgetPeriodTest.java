package com.tokenledger.budget;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link BudgetPeriod} 순수 단위 테스트.
 *
 * <p>4가지 주기(DAILY/WEEKLY/MONTHLY/YEARLY)의 기간 경계·길이 계산이 결정적임을 검증한다.
 * 모든 기준 시각은 UTC 고정 리터럴이며 절대 now() 를 호출하지 않는다.
 *
 * <p>WEEKLY 는 Postgres {@code date_trunc('week')} 와 동일하게 월요일 시작이어야 한다.
 * 기준일 2026-06-17 은 수요일이므로 그 주의 월요일은 2026-06-15 이다.
 */
class BudgetPeriodTest {

    // 2026-06-17 14:30:45Z = 수요일 (그 주 월요일 = 2026-06-15)
    private static final OffsetDateTime WEDNESDAY =
            OffsetDateTime.of(2026, 6, 17, 14, 30, 45, 123_000_000, ZoneOffset.UTC);

    // ── fromString ──────────────────────────────────────────────────────────

    @Test
    @DisplayName("fromString — 4가지 주기 문자열을 enum 으로 매핑한다 (대소문자 무시)")
    void fromString_allFourPeriods() {
        assertThat(BudgetPeriod.fromString("DAILY")).isEqualTo(BudgetPeriod.DAILY);
        assertThat(BudgetPeriod.fromString("WEEKLY")).isEqualTo(BudgetPeriod.WEEKLY);
        assertThat(BudgetPeriod.fromString("MONTHLY")).isEqualTo(BudgetPeriod.MONTHLY);
        assertThat(BudgetPeriod.fromString("YEARLY")).isEqualTo(BudgetPeriod.YEARLY);
        assertThat(BudgetPeriod.fromString("monthly")).isEqualTo(BudgetPeriod.MONTHLY);
    }

    @Test
    @DisplayName("fromString — 알 수 없는 주기는 IllegalArgumentException")
    void fromString_unknown_throws() {
        assertThatThrownBy(() -> BudgetPeriod.fromString("HOURLY"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("HOURLY");
    }

    // ── periodStart: DAILY ───────────────────────────────────────────────────

    @Test
    @DisplayName("DAILY — 오늘 00:00:00Z 로 정규화")
    void daily_startOfToday() {
        OffsetDateTime start = BudgetPeriod.DAILY.periodStart(WEDNESDAY);
        assertThat(start).isEqualTo(OffsetDateTime.of(2026, 6, 17, 0, 0, 0, 0, ZoneOffset.UTC));
    }

    // ── periodStart: WEEKLY (월요일 기준) ─────────────────────────────────────

    @Test
    @DisplayName("WEEKLY — 그 주 월요일 00:00:00Z (date_trunc('week') 일치)")
    void weekly_startOfMonday() {
        OffsetDateTime start = BudgetPeriod.WEEKLY.periodStart(WEDNESDAY);
        // 2026-06-17 은 수요일 → 그 주 월요일 = 2026-06-15
        assertThat(start).isEqualTo(OffsetDateTime.of(2026, 6, 15, 0, 0, 0, 0, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("WEEKLY — 월요일 당일이면 그날 00:00:00Z 그대로")
    void weekly_onMonday_sameDay() {
        OffsetDateTime monday = OffsetDateTime.of(2026, 6, 15, 9, 0, 0, 0, ZoneOffset.UTC);
        assertThat(BudgetPeriod.WEEKLY.periodStart(monday))
                .isEqualTo(OffsetDateTime.of(2026, 6, 15, 0, 0, 0, 0, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("WEEKLY — 일요일이면 그 주 월요일(직전 월요일)로")
    void weekly_onSunday_previousMonday() {
        // 2026-06-21 은 일요일 → 그 주 월요일 = 2026-06-15
        OffsetDateTime sunday = OffsetDateTime.of(2026, 6, 21, 23, 59, 0, 0, ZoneOffset.UTC);
        assertThat(BudgetPeriod.WEEKLY.periodStart(sunday))
                .isEqualTo(OffsetDateTime.of(2026, 6, 15, 0, 0, 0, 0, ZoneOffset.UTC));
    }

    // ── periodStart: MONTHLY ─────────────────────────────────────────────────

    @Test
    @DisplayName("MONTHLY — 그 달 1일 00:00:00Z 로 정규화")
    void monthly_firstOfMonth() {
        assertThat(BudgetPeriod.MONTHLY.periodStart(WEDNESDAY))
                .isEqualTo(OffsetDateTime.of(2026, 6, 1, 0, 0, 0, 0, ZoneOffset.UTC));
    }

    // ── periodStart: YEARLY ──────────────────────────────────────────────────

    @Test
    @DisplayName("YEARLY — 그 해 1월 1일 00:00:00Z 로 정규화")
    void yearly_firstOfYear() {
        assertThat(BudgetPeriod.YEARLY.periodStart(WEDNESDAY))
                .isEqualTo(OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC));
    }

    // ── periodStart: 비-UTC 입력 정규화 ───────────────────────────────────────

    @Test
    @DisplayName("periodStart — 비-UTC offset 입력도 UTC 기준으로 정규화한다")
    void periodStart_normalizesToUtc() {
        // 2026-06-17 02:00 +09:00 == 2026-06-16 17:00Z (UTC 로는 6/16)
        OffsetDateTime kst = OffsetDateTime.of(2026, 6, 17, 2, 0, 0, 0, ZoneOffset.ofHours(9));
        assertThat(BudgetPeriod.DAILY.periodStart(kst))
                .isEqualTo(OffsetDateTime.of(2026, 6, 16, 0, 0, 0, 0, ZoneOffset.UTC));
    }

    // ── periodEnd ────────────────────────────────────────────────────────────

    @Test
    @DisplayName("periodEnd — DAILY +1일, WEEKLY +7일, MONTHLY +1달, YEARLY +1년")
    void periodEnd_perPeriod() {
        OffsetDateTime dayStart = BudgetPeriod.DAILY.periodStart(WEDNESDAY);
        assertThat(BudgetPeriod.DAILY.periodEnd(dayStart))
                .isEqualTo(OffsetDateTime.of(2026, 6, 18, 0, 0, 0, 0, ZoneOffset.UTC));

        OffsetDateTime weekStart = BudgetPeriod.WEEKLY.periodStart(WEDNESDAY);
        assertThat(BudgetPeriod.WEEKLY.periodEnd(weekStart))
                .isEqualTo(OffsetDateTime.of(2026, 6, 22, 0, 0, 0, 0, ZoneOffset.UTC));

        OffsetDateTime monthStart = BudgetPeriod.MONTHLY.periodStart(WEDNESDAY);
        assertThat(BudgetPeriod.MONTHLY.periodEnd(monthStart))
                .isEqualTo(OffsetDateTime.of(2026, 7, 1, 0, 0, 0, 0, ZoneOffset.UTC));

        OffsetDateTime yearStart = BudgetPeriod.YEARLY.periodStart(WEDNESDAY);
        assertThat(BudgetPeriod.YEARLY.periodEnd(yearStart))
                .isEqualTo(OffsetDateTime.of(2027, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC));
    }

    // ── periodLengthDays ─────────────────────────────────────────────────────

    @Test
    @DisplayName("periodLengthDays — DAILY=1, WEEKLY=7")
    void lengthDays_dailyWeekly() {
        OffsetDateTime dayStart = BudgetPeriod.DAILY.periodStart(WEDNESDAY);
        assertThat(BudgetPeriod.DAILY.periodLengthDays(dayStart)).isEqualTo(1);

        OffsetDateTime weekStart = BudgetPeriod.WEEKLY.periodStart(WEDNESDAY);
        assertThat(BudgetPeriod.WEEKLY.periodLengthDays(weekStart)).isEqualTo(7);
    }

    @Test
    @DisplayName("periodLengthDays — MONTHLY 는 해당 달 일수 (6월=30, 2월 윤년=29, 평년=28)")
    void lengthDays_monthly() {
        // 2026-06 = 30일
        assertThat(BudgetPeriod.MONTHLY.periodLengthDays(
                OffsetDateTime.of(2026, 6, 1, 0, 0, 0, 0, ZoneOffset.UTC))).isEqualTo(30);
        // 2026-02 = 평년 28일
        assertThat(BudgetPeriod.MONTHLY.periodLengthDays(
                OffsetDateTime.of(2026, 2, 1, 0, 0, 0, 0, ZoneOffset.UTC))).isEqualTo(28);
        // 2024-02 = 윤년 29일
        assertThat(BudgetPeriod.MONTHLY.periodLengthDays(
                OffsetDateTime.of(2024, 2, 1, 0, 0, 0, 0, ZoneOffset.UTC))).isEqualTo(29);
    }

    @Test
    @DisplayName("periodLengthDays — YEARLY 는 평년 365, 윤년 366")
    void lengthDays_yearly() {
        // 2026 = 평년 365일
        assertThat(BudgetPeriod.YEARLY.periodLengthDays(
                OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC))).isEqualTo(365);
        // 2024 = 윤년 366일
        assertThat(BudgetPeriod.YEARLY.periodLengthDays(
                OffsetDateTime.of(2024, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC))).isEqualTo(366);
    }
}
