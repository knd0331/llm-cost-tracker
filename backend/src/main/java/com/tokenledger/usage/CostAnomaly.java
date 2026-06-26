package com.tokenledger.usage;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * 비용 이상치(cost anomaly) 엔티티 — cost_anomaly 테이블 매핑 (기능 ②).
 *
 * <p>{@link AnomalyDetectionService} 가 usage_daily_rollup 시계열에서 스코프별
 * trailing-window z-score 를 계산하여 플래그한 급등을 영속화한 결과다.
 * (usage_date, scope, scope_key) 가 유니크하며 UPSERT 로 멱등 갱신된다.
 */
@Entity
@Table(name = "cost_anomaly")
public class CostAnomaly {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 급등이 발생한 UTC 일자 */
    @Column(name = "usage_date", nullable = false)
    private LocalDate usageDate;

    /** 스코프: GLOBAL | PROJECT | MODEL */
    @Column(name = "scope", nullable = false, length = 50)
    private String scope;

    /** project_tag 또는 model; GLOBAL 은 NULL */
    @Column(name = "scope_key", length = 200)
    private String scopeKey;

    /** 그 날의 관측 비용 */
    @Column(name = "observed", nullable = false, precision = 18, scale = 6)
    private BigDecimal observed;

    /** trailing-window 평균 */
    @Column(name = "baseline", nullable = false, precision = 18, scale = 6)
    private BigDecimal baseline;

    /** z-score */
    @Column(name = "z_score", nullable = false, precision = 10, scale = 4)
    private BigDecimal zScore;

    /** 탐지 시각 (DB DEFAULT NOW()) */
    @Column(name = "detected_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime detectedAt;

    protected CostAnomaly() {
    }

    public Long getId() {
        return id;
    }

    public LocalDate getUsageDate() {
        return usageDate;
    }

    public String getScope() {
        return scope;
    }

    public String getScopeKey() {
        return scopeKey;
    }

    public BigDecimal getObserved() {
        return observed;
    }

    public BigDecimal getBaseline() {
        return baseline;
    }

    public BigDecimal getZScore() {
        return zScore;
    }

    public OffsetDateTime getDetectedAt() {
        return detectedAt;
    }
}
