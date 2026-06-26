package com.tokenledger.usage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.OptionalDouble;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * {@link AnomalyDetector} 순수 단위 테스트 (기능 ②).
 *
 * <p>결정성 보장: now()/random 미사용, 고정 시계열 입력만 사용한다.
 * trailing-window z-score 의 핵심 통계 규약을 검증한다:
 * <ul>
 *   <li>평평한 시계열 + 1일 6배 급등 → 그 날만 z ≥ threshold 로 탐지</li>
 *   <li>완만한 상승 시계열 → 이상치 없음</li>
 *   <li>표본표준편차 0(모두 동일) → 계산 불가(not-computable) → 이상치 아님</li>
 *   <li>prior 일수가 minPrior 미만 → 건너뜀</li>
 *   <li>양의 급등만 탐지(음의 dip 은 무시) — 비용 급등이 관심사</li>
 * </ul>
 */
class AnomalyDetectorTest {

    private static final LocalDate D0 = LocalDate.of(2026, 6, 1);

    /** D0 부터 i 일 후 일자. */
    private static LocalDate day(int i) {
        return D0.plusDays(i);
    }

    // ── zScore: 순수 통계 함수 ─────────────────────────────────────────────

    @Test
    @DisplayName("zScore: 평평한 trailing + 급등 관측치 → 큰 양의 z")
    void zScore_flatTrailingWithSpike_largePositiveZ() {
        // trailing 평균 10, 표본표준편차 0... 이 아니라 약간의 변동을 둔다
        double[] trailing = {10.0, 11.0, 9.0, 10.0};
        OptionalDouble z = AnomalyDetector.zScore(60.0, trailing, 3);

        assertThat(z).isPresent();
        // mean=10, sample stddev = sqrt(((0)+(1)+(1)+(0))/3)= sqrt(2/3)≈0.8165
        // z = (60-10)/0.8165 ≈ 61.2
        assertThat(z.getAsDouble()).isGreaterThan(10.0);
    }

    @Test
    @DisplayName("zScore: 표본표준편차 0(모두 동일) → 계산 불가(empty)")
    void zScore_zeroStddev_notComputable() {
        double[] trailing = {5.0, 5.0, 5.0, 5.0};
        OptionalDouble z = AnomalyDetector.zScore(50.0, trailing, 3);
        assertThat(z).isEmpty();
    }

    @Test
    @DisplayName("zScore: trailing 길이가 minPrior 미만 → 계산 불가(empty)")
    void zScore_fewerThanMinPrior_notComputable() {
        double[] trailing = {10.0, 12.0}; // 2개 < minPrior 3
        OptionalDouble z = AnomalyDetector.zScore(60.0, trailing, 3);
        assertThat(z).isEmpty();
    }

    @Test
    @DisplayName("zScore: 표본표준편차는 n-1 기준 (모집단 아님)")
    void zScore_usesSampleStddev() {
        // trailing {2,4,4,4,5,5,7,9}: mean=5, sample variance = 32/7 ≈ 4.571, sample stddev ≈ 2.138
        double[] trailing = {2, 4, 4, 4, 5, 5, 7, 9};
        OptionalDouble z = AnomalyDetector.zScore(5.0 + 2.138090158, trailing, 3);
        assertThat(z).isPresent();
        // 관측치가 mean + 1 sample-stddev → z ≈ 1.0
        assertThat(z.getAsDouble()).isCloseTo(1.0, within(1e-3));
    }

    // ── detect: 시계열 전체 스캔 ───────────────────────────────────────────

    @Test
    @DisplayName("detect: 평평한 시계열 + 1일 6배 급등 → 그 날만 탐지")
    void detect_flatSeriesWithOneSpike_detectsOnlySpikeDay() {
        // 0~5일: ~10 으로 평평, 6일: 60 (6배 급등)
        List<AnomalyDetector.DailyPoint> series = List.of(
                new AnomalyDetector.DailyPoint(day(0), 10.0),
                new AnomalyDetector.DailyPoint(day(1), 11.0),
                new AnomalyDetector.DailyPoint(day(2), 9.0),
                new AnomalyDetector.DailyPoint(day(3), 10.0),
                new AnomalyDetector.DailyPoint(day(4), 11.0),
                new AnomalyDetector.DailyPoint(day(5), 9.0),
                new AnomalyDetector.DailyPoint(day(6), 60.0)
        );

        List<AnomalyDetector.Anomaly> found =
                AnomalyDetector.detect(series, 14, 3, 3.0);

        assertThat(found).hasSize(1);
        AnomalyDetector.Anomaly a = found.get(0);
        assertThat(a.date()).isEqualTo(day(6));
        assertThat(a.observed()).isEqualTo(60.0);
        // baseline 은 trailing(앞 6일) 평균 = 10
        assertThat(a.baseline()).isCloseTo(10.0, within(1e-9));
        assertThat(a.zScore()).isGreaterThanOrEqualTo(3.0);
    }

    @Test
    @DisplayName("detect: 완만하게 상승하는 시계열 → 이상치 없음")
    void detect_smoothlyRisingSeries_noAnomaly() {
        List<AnomalyDetector.DailyPoint> series = List.of(
                new AnomalyDetector.DailyPoint(day(0), 10.0),
                new AnomalyDetector.DailyPoint(day(1), 12.0),
                new AnomalyDetector.DailyPoint(day(2), 14.0),
                new AnomalyDetector.DailyPoint(day(3), 16.0),
                new AnomalyDetector.DailyPoint(day(4), 18.0),
                new AnomalyDetector.DailyPoint(day(5), 20.0),
                new AnomalyDetector.DailyPoint(day(6), 22.0)
        );

        List<AnomalyDetector.Anomaly> found =
                AnomalyDetector.detect(series, 14, 3, 3.0);

        assertThat(found).isEmpty();
    }

    @Test
    @DisplayName("detect: 모두 동일한 시계열(stddev 0) → 이상치 없음(계산 불가)")
    void detect_constantSeries_noAnomaly() {
        List<AnomalyDetector.DailyPoint> series = List.of(
                new AnomalyDetector.DailyPoint(day(0), 5.0),
                new AnomalyDetector.DailyPoint(day(1), 5.0),
                new AnomalyDetector.DailyPoint(day(2), 5.0),
                new AnomalyDetector.DailyPoint(day(3), 5.0),
                new AnomalyDetector.DailyPoint(day(4), 5.0)
        );

        List<AnomalyDetector.Anomaly> found =
                AnomalyDetector.detect(series, 14, 3, 3.0);

        assertThat(found).isEmpty();
    }

    @Test
    @DisplayName("detect: minPrior 미만 prior 인 초반 일자는 건너뛴다")
    void detect_skipsDaysWithFewerThanMinPrior() {
        // minPrior=3 → 처음 3일(index 0,1,2)은 prior<3 이라 평가 대상 아님.
        // index 3 만 prior 3개를 갖는다. 그 날을 급등시키면 탐지되어야 한다.
        List<AnomalyDetector.DailyPoint> series = List.of(
                new AnomalyDetector.DailyPoint(day(0), 10.0),
                new AnomalyDetector.DailyPoint(day(1), 11.0),
                new AnomalyDetector.DailyPoint(day(2), 9.0),
                new AnomalyDetector.DailyPoint(day(3), 80.0)
        );

        List<AnomalyDetector.Anomaly> found =
                AnomalyDetector.detect(series, 14, 3, 3.0);

        // index 3 만 평가 가능하며 급등 → 정확히 그 날만 탐지
        assertThat(found).hasSize(1);
        assertThat(found.get(0).date()).isEqualTo(day(3));
    }

    @Test
    @DisplayName("detect: 음의 dip(급락)은 양의 급등만 탐지하므로 무시한다")
    void detect_negativeDip_ignored() {
        List<AnomalyDetector.DailyPoint> series = List.of(
                new AnomalyDetector.DailyPoint(day(0), 50.0),
                new AnomalyDetector.DailyPoint(day(1), 51.0),
                new AnomalyDetector.DailyPoint(day(2), 49.0),
                new AnomalyDetector.DailyPoint(day(3), 50.0),
                new AnomalyDetector.DailyPoint(day(4), 51.0),
                new AnomalyDetector.DailyPoint(day(5), 49.0),
                new AnomalyDetector.DailyPoint(day(6), 1.0) // 급락(음의 z)
        );

        List<AnomalyDetector.Anomaly> found =
                AnomalyDetector.detect(series, 14, 3, 3.0);

        assertThat(found).isEmpty();
    }

    @Test
    @DisplayName("detect: trailing 윈도우는 최근 window 일로 제한된다")
    void detect_trailingWindowLimited() {
        // window=3 이면 평가일 직전 3일만 baseline 에 들어간다.
        // index 0..4 는 10 평평, index 5 는 50 으로 급등.
        // index 5 의 trailing 은 index 2,3,4 = {10,10,10}? → stddev 0 이면 탐지 불가.
        // 변동을 주어 window 제한이 동작함을 본다.
        List<AnomalyDetector.DailyPoint> series = List.of(
                new AnomalyDetector.DailyPoint(day(0), 100.0), // window=3 이면 이 값은 index5 baseline 에서 제외
                new AnomalyDetector.DailyPoint(day(1), 100.0),
                new AnomalyDetector.DailyPoint(day(2), 10.0),
                new AnomalyDetector.DailyPoint(day(3), 11.0),
                new AnomalyDetector.DailyPoint(day(4), 9.0),
                new AnomalyDetector.DailyPoint(day(5), 60.0)
        );

        List<AnomalyDetector.Anomaly> found =
                AnomalyDetector.detect(series, 3, 3, 3.0);

        // index5 trailing = {10,11,9} (앞쪽 100 두 개는 window=3 으로 제외) → mean 10, 급등 탐지
        assertThat(found).hasSize(1);
        AnomalyDetector.Anomaly a = found.get(0);
        assertThat(a.date()).isEqualTo(day(5));
        assertThat(a.baseline()).isCloseTo(10.0, within(1e-9));
    }
}
