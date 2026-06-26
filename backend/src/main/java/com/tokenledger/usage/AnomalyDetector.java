package com.tokenledger.usage;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;

/**
 * 비용 이상치 탐지기 (기능 ②) — 순수/무상태 통계 컴포넌트.
 *
 * <p>ML 이 아니라 설명 가능한 trailing-window z-score 다. 일별 비용 시계열에서
 * 각 일자의 직전 최대 {@code window} 일(strictly before)을 baseline 으로 삼아
 * 평균과 <b>표본표준편차(n-1)</b> 를 구하고 z = (관측치 - 평균) / 표준편차 를 계산한다.
 * 비용 <b>급등(positive spike)</b> 만 관심사이므로 z ≥ threshold 인 양의 이상치만 반환한다.
 *
 * <p>결정적이다 — now()/random 을 호출하지 않는다. 동일 입력에 항상 동일 결과.
 */
public final class AnomalyDetector {

    private AnomalyDetector() {
    }

    /** 일별 시계열의 한 점: (UTC 일자, 그 날 비용). */
    public record DailyPoint(LocalDate date, double cost) {
    }

    /**
     * 탐지된 이상치.
     *
     * @param date     급등이 발생한 일자
     * @param observed 그 날 관측 비용
     * @param baseline trailing-window 평균
     * @param zScore   z-score (양수, threshold 이상)
     */
    public record Anomaly(LocalDate date, double observed, double baseline, double zScore) {
    }

    /**
     * trailing 표본에 대한 z-score 를 계산한다.
     *
     * <p>계산 불가({@link OptionalDouble#empty()}) 조건:
     * <ul>
     *   <li>{@code trailing.length < minPrior} — 신뢰할 baseline 을 만들 prior 가 부족</li>
     *   <li>표본표준편차(n-1) == 0 — 모든 trailing 값이 동일하여 분산 없음</li>
     * </ul>
     *
     * @param observed 관측치
     * @param trailing 직전 일자들의 값(순서 무관; 평균/표준편차에만 사용)
     * @param minPrior 계산에 필요한 최소 prior 일수
     * @return z-score, 또는 계산 불가 시 empty
     */
    public static OptionalDouble zScore(double observed, double[] trailing, int minPrior) {
        if (trailing == null || trailing.length < minPrior) {
            return OptionalDouble.empty();
        }
        int n = trailing.length;

        double sum = 0.0;
        for (double v : trailing) {
            sum += v;
        }
        double mean = sum / n;

        double sqDiff = 0.0;
        for (double v : trailing) {
            double d = v - mean;
            sqDiff += d * d;
        }
        // 표본분산 (n-1). n>=minPrior>=2 가 보장되면 분모 0 위험 없음.
        double sampleVariance = sqDiff / (n - 1);
        double sampleStddev = Math.sqrt(sampleVariance);

        if (sampleStddev == 0.0) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of((observed - mean) / sampleStddev);
    }

    /**
     * 정렬된 일별 시계열을 스캔하여 양의 급등 이상치를 찾는다.
     *
     * <p>각 일자에 대해 직전 최대 {@code window} 일(strictly before)을 trailing baseline 으로
     * 삼는다. prior 가 {@code minPrior} 이상이고 z ≥ {@code threshold} 인 경우에만 이상치로 본다.
     * 음의 이상치(급락)는 무시한다.
     *
     * @param sortedDailySeries 일자 오름차순 일별 시계열 (호출자가 정렬 보장)
     * @param window            trailing baseline 윈도우 크기(일)
     * @param minPrior          평가에 필요한 최소 prior 일수
     * @param threshold         z-score 임계값
     * @return 탐지된 이상치 목록 (일자 오름차순)
     */
    public static List<Anomaly> detect(
            List<DailyPoint> sortedDailySeries,
            int window,
            int minPrior,
            double threshold) {

        List<Anomaly> anomalies = new ArrayList<>();
        if (sortedDailySeries == null || sortedDailySeries.isEmpty()) {
            return anomalies;
        }

        for (int i = 0; i < sortedDailySeries.size(); i++) {
            DailyPoint current = sortedDailySeries.get(i);

            // trailing = 직전 최대 window 일 (strictly before i)
            int start = Math.max(0, i - window);
            int priorCount = i - start;
            if (priorCount < minPrior) {
                continue;
            }

            double[] trailing = new double[priorCount];
            for (int j = 0; j < priorCount; j++) {
                trailing[j] = sortedDailySeries.get(start + j).cost();
            }

            OptionalDouble z = zScore(current.cost(), trailing, minPrior);
            if (z.isEmpty()) {
                continue;
            }
            double zValue = z.getAsDouble();
            // 양의 급등만 (z ≥ threshold). 음의 dip 은 무시.
            if (zValue >= threshold) {
                double baseline = mean(trailing);
                anomalies.add(new Anomaly(current.date(), current.cost(), baseline, zValue));
            }
        }
        return anomalies;
    }

    private static double mean(double[] values) {
        double sum = 0.0;
        for (double v : values) {
            sum += v;
        }
        return sum / values.length;
    }
}
