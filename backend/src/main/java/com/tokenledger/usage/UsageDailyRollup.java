package com.tokenledger.usage;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 일별 사용량 사전계산(rollup) 엔티티.
 * usage_daily_rollup 테이블에 매핑된다.
 *
 * <p>raw usage_event 를 (UTC 일자, project_tag, model, api_key_id) 버킷으로 사전 집계한 결과로,
 * ①예측 / ②이상탐지가 raw 스캔 대신 이 테이블을 읽는다. 전체 재계산({@link UsageRollupService})으로만
 * 채워지며, 수집 경로와는 디커플링되어 있다.
 *
 * <p>비용 규칙은 {@link UsageAggregationQueryService} 와 정합한다:
 * totalCost 는 unpriced=false 행의 cost 합계만, 토큰/카운트는 전체 행을 집계한다.
 * 일자({@code usageDate})는 UTC 기준 버킷이다.
 */
@Entity
@Table(name = "usage_daily_rollup")
public class UsageDailyRollup {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** UTC 기준 일자 버킷 */
    @Column(name = "usage_date", nullable = false)
    private LocalDate usageDate;

    /** 프로젝트/테넌트 식별자 (선택; NULL 은 단일 버킷으로 collapse) */
    @Column(name = "project_tag", length = 100)
    private String projectTag;

    /** 모델 식별자 */
    @Column(name = "model", nullable = false, length = 200)
    private String model;

    /** 비용을 발생시킨 API 키 식별자 (선택; NULL 은 단일 버킷으로 collapse) */
    @Column(name = "api_key_id")
    private Long apiKeyId;

    /** unpriced=false 인 이벤트의 cost 합계 */
    @Column(name = "total_cost", nullable = false, precision = 18, scale = 6)
    private BigDecimal totalCost = BigDecimal.ZERO;

    /** 입력 토큰 합계 (unpriced 포함 전체 행) */
    @Column(name = "total_input", nullable = false)
    private long totalInput = 0L;

    /** 출력 토큰 합계 (unpriced 포함 전체 행) */
    @Column(name = "total_output", nullable = false)
    private long totalOutput = 0L;

    /** 이벤트 수 (unpriced 포함 전체 행) */
    @Column(name = "event_count", nullable = false)
    private long eventCount = 0L;

    protected UsageDailyRollup() {}

    public UsageDailyRollup(LocalDate usageDate, String projectTag, String model,
                            Long apiKeyId, BigDecimal totalCost,
                            long totalInput, long totalOutput, long eventCount) {
        this.usageDate = usageDate;
        this.projectTag = projectTag;
        this.model = model;
        this.apiKeyId = apiKeyId;
        this.totalCost = totalCost;
        this.totalInput = totalInput;
        this.totalOutput = totalOutput;
        this.eventCount = eventCount;
    }

    public Long getId() { return id; }
    public LocalDate getUsageDate() { return usageDate; }
    public String getProjectTag() { return projectTag; }
    public String getModel() { return model; }
    public Long getApiKeyId() { return apiKeyId; }
    public BigDecimal getTotalCost() { return totalCost; }
    public long getTotalInput() { return totalInput; }
    public long getTotalOutput() { return totalOutput; }
    public long getEventCount() { return eventCount; }
}
