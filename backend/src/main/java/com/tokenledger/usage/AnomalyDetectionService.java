package com.tokenledger.usage;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 비용 이상치 탐지 서비스 (기능 ②).
 *
 * <p>사전계산 테이블 {@code usage_daily_rollup}(③) 에서 스코프별 일별 비용 시계열을 만들고,
 * 순수 컴포넌트 {@link AnomalyDetector} 로 trailing-window z-score 를 계산하여
 * 통계적으로 극단적인 급등을 {@code cost_anomaly} 에 UPSERT 한다.
 *
 * <p><b>스코프 3종</b> (cost basis = total_cost):
 * <ul>
 *   <li>GLOBAL — usage_date 별 total_cost 합 (scope_key=NULL)</li>
 *   <li>PROJECT — (usage_date, project_tag) 별 합 (scope_key=project_tag)</li>
 *   <li>MODEL — (usage_date, model) 별 합 (scope_key=model)</li>
 * </ul>
 *
 * <p><b>멱등성</b>: {@code INSERT ... ON CONFLICT (usage_date, scope, scope_key) DO UPDATE} 로
 * 재실행해도 중복이 쌓이지 않고 동일 키는 최신 관측치로 갱신된다. detected_at 도 갱신한다.
 *
 * <p>예산/예측이 놓치는 서브시리즈 급등(예: 한 모델이 하룻밤 6배 — GLOBAL 은 한도 이내)을 잡는다.
 */
@Service
public class AnomalyDetectionService {

    private static final Logger log = LoggerFactory.getLogger(AnomalyDetectionService.class);

    // 스코프별 일별 시계열 집계. project_tag/model 이 NULL 인 행은 해당 스코프 시계열에서 제외한다
    // (NULL 키는 PROJECT/MODEL 서브시리즈로 의미가 없으므로). GLOBAL 은 전체 합산이므로 NULL 무관.
    private static final String GLOBAL_SERIES_SQL = """
            SELECT usage_date, SUM(total_cost) AS cost
            FROM usage_daily_rollup
            GROUP BY usage_date
            ORDER BY usage_date ASC
            """;

    private static final String PROJECT_SERIES_SQL = """
            SELECT usage_date, project_tag AS scope_key, SUM(total_cost) AS cost
            FROM usage_daily_rollup
            WHERE project_tag IS NOT NULL
            GROUP BY usage_date, project_tag
            ORDER BY project_tag ASC, usage_date ASC
            """;

    private static final String MODEL_SERIES_SQL = """
            SELECT usage_date, model AS scope_key, SUM(total_cost) AS cost
            FROM usage_daily_rollup
            GROUP BY usage_date, model
            ORDER BY model ASC, usage_date ASC
            """;

    // (usage_date, scope, scope_key) 유니크 제약(NULLS NOT DISTINCT) 충돌 시 관측치/평균/z/탐지시각 갱신.
    private static final String UPSERT_SQL = """
            INSERT INTO cost_anomaly (usage_date, scope, scope_key, observed, baseline, z_score, detected_at)
            VALUES (:usageDate, :scope, :scopeKey, :observed, :baseline, :zScore, NOW())
            ON CONFLICT (usage_date, scope, scope_key) DO UPDATE
            SET observed = EXCLUDED.observed,
                baseline = EXCLUDED.baseline,
                z_score = EXCLUDED.z_score,
                detected_at = EXCLUDED.detected_at
            """;

    private final EntityManager entityManager;
    private final int window;
    private final int minPrior;
    private final double threshold;

    public AnomalyDetectionService(
            EntityManager entityManager,
            @Value("${app.anomaly.window:14}") int window,
            @Value("${app.anomaly.min-prior:3}") int minPrior,
            @Value("${app.anomaly.threshold:3.0}") double threshold) {
        this.entityManager = entityManager;
        this.window = window;
        this.minPrior = minPrior;
        this.threshold = threshold;
    }

    /**
     * 전체 스코프(GLOBAL/PROJECT/MODEL)에 대해 이상치를 탐지하고 UPSERT 한다. 멱등하다.
     *
     * @return UPSERT 된 이상치 행 수 (탐지된 급등 수)
     */
    @Transactional
    public int detectAll() {
        int total = 0;
        total += detectGlobal();
        total += detectKeyed("PROJECT", PROJECT_SERIES_SQL);
        total += detectKeyed("MODEL", MODEL_SERIES_SQL);
        log.info("[Anomaly] 이상치 탐지 완료: {} 건 (window={}, minPrior={}, threshold={})",
                total, window, minPrior, threshold);
        return total;
    }

    // ── GLOBAL: 단일 시계열 ────────────────────────────────────────────────

    private int detectGlobal() {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery(GLOBAL_SERIES_SQL).getResultList();

        List<AnomalyDetector.DailyPoint> series = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            series.add(new AnomalyDetector.DailyPoint(toLocalDate(row[0]), toDouble(row[1])));
        }

        List<AnomalyDetector.Anomaly> anomalies =
                AnomalyDetector.detect(series, window, minPrior, threshold);
        for (AnomalyDetector.Anomaly a : anomalies) {
            upsert(a, "GLOBAL", null);
        }
        return anomalies.size();
    }

    // ── PROJECT / MODEL: 키별로 시계열을 쪼개어 각각 탐지 ──────────────────────

    private int detectKeyed(String scope, String sql) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery(sql).getResultList();

        int detected = 0;
        // 쿼리가 scope_key ASC, usage_date ASC 로 정렬되어 있으므로 키가 바뀌는 경계에서 시계열을 끊는다.
        String currentKey = null;
        List<AnomalyDetector.DailyPoint> series = new ArrayList<>();

        for (Object[] row : rows) {
            LocalDate date = toLocalDate(row[0]);
            String key = (String) row[1];
            double cost = toDouble(row[2]);

            if (currentKey == null) {
                currentKey = key;
            } else if (!currentKey.equals(key)) {
                detected += flush(scope, currentKey, series);
                series = new ArrayList<>();
                currentKey = key;
            }
            series.add(new AnomalyDetector.DailyPoint(date, cost));
        }
        // 마지막 키 시계열 처리
        if (currentKey != null) {
            detected += flush(scope, currentKey, series);
        }
        return detected;
    }

    private int flush(String scope, String scopeKey, List<AnomalyDetector.DailyPoint> series) {
        List<AnomalyDetector.Anomaly> anomalies =
                AnomalyDetector.detect(series, window, minPrior, threshold);
        for (AnomalyDetector.Anomaly a : anomalies) {
            upsert(a, scope, scopeKey);
        }
        return anomalies.size();
    }

    // ── UPSERT ─────────────────────────────────────────────────────────────

    private void upsert(AnomalyDetector.Anomaly a, String scope, String scopeKey) {
        Query q = entityManager.createNativeQuery(UPSERT_SQL);
        q.setParameter("usageDate", a.date());
        q.setParameter("scope", scope);
        q.setParameter("scopeKey", scopeKey);
        q.setParameter("observed", BigDecimal.valueOf(a.observed()));
        q.setParameter("baseline", BigDecimal.valueOf(a.baseline()));
        q.setParameter("zScore", BigDecimal.valueOf(a.zScore()));
        q.executeUpdate();
    }

    // ── 타입 변환 헬퍼 (네이티브 쿼리 결과는 드라이버별 타입이 섞일 수 있다) ────────

    private static LocalDate toLocalDate(Object value) {
        if (value instanceof LocalDate ld) {
            return ld;
        }
        if (value instanceof Date sqlDate) {
            return sqlDate.toLocalDate();
        }
        throw new IllegalStateException("usage_date 변환 불가 타입: " + value.getClass());
    }

    private static double toDouble(Object value) {
        if (value instanceof BigDecimal bd) {
            return bd.doubleValue();
        }
        if (value instanceof Number num) {
            return num.doubleValue();
        }
        throw new IllegalStateException("cost 변환 불가 타입: " + value.getClass());
    }
}
