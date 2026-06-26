package com.tokenledger.usage;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * LLM API 호출 이벤트 엔티티.
 * usage_event 테이블에 매핑된다.
 * event_id 기반 멱등 수집을 지원한다.
 */
@Entity
@Table(name = "usage_event")
public class UsageEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 클라이언트가 제공하는 멱등 키 (유니크) */
    @Column(name = "event_id", nullable = false, unique = true, length = 255)
    private String eventId;

    /** 공급자 식별자 (openai, anthropic 등) */
    @Column(name = "provider", nullable = false, length = 100)
    private String provider;

    /** 모델 식별자 (gpt-4o, claude-3-5-sonnet 등) */
    @Column(name = "model", nullable = false, length = 200)
    private String model;

    /** 입력 토큰 수 */
    @Column(name = "input_tokens", nullable = false)
    private long inputTokens = 0L;

    /** 출력 토큰 수 */
    @Column(name = "output_tokens", nullable = false)
    private long outputTokens = 0L;

    /** 서버 산정 USD 비용 */
    @Column(name = "cost", nullable = false, precision = 18, scale = 6)
    private BigDecimal cost = BigDecimal.ZERO;

    /** 단가 없이 저장된 경우 true — 이후 재산정 필요 */
    @Column(name = "unpriced", nullable = false)
    private boolean unpriced = false;

    /** 프로젝트/테넌트 식별자 (선택) */
    @Column(name = "project_tag", length = 100)
    private String projectTag;

    /** 비용을 발생시킨 API 키 식별자 (선택; 레거시 이벤트는 NULL) */
    @Column(name = "api_key_id")
    private Long apiKeyId;

    /** 실제 LLM 호출 발생 시각 */
    @Column(name = "occurred_at", nullable = false, columnDefinition = "timestamptz")
    private OffsetDateTime occurredAt;

    @Column(name = "created_at", nullable = false, updatable = false,
            columnDefinition = "timestamptz")
    private OffsetDateTime createdAt = OffsetDateTime.now();

    protected UsageEvent() {}

    public UsageEvent(String eventId, String provider, String model,
                      long inputTokens, long outputTokens,
                      BigDecimal cost, boolean unpriced,
                      String projectTag, OffsetDateTime occurredAt,
                      Long apiKeyId) {
        this.eventId = eventId;
        this.provider = provider;
        this.model = model;
        this.inputTokens = inputTokens;
        this.outputTokens = outputTokens;
        this.cost = cost;
        this.unpriced = unpriced;
        this.projectTag = projectTag;
        this.occurredAt = occurredAt;
        this.apiKeyId = apiKeyId;
    }

    public Long getId() { return id; }
    public String getEventId() { return eventId; }
    public String getProvider() { return provider; }
    public String getModel() { return model; }
    public long getInputTokens() { return inputTokens; }
    public long getOutputTokens() { return outputTokens; }
    public BigDecimal getCost() { return cost; }
    public boolean isUnpriced() { return unpriced; }
    public String getProjectTag() { return projectTag; }
    public Long getApiKeyId() { return apiKeyId; }
    public OffsetDateTime getOccurredAt() { return occurredAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
}
