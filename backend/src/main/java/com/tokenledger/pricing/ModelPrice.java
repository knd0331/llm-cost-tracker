package com.tokenledger.pricing;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * LLM 모델 토큰 단가 카탈로그 엔티티.
 * model_price 테이블에 매핑된다.
 */
@Entity
@Table(name = "model_price")
public class ModelPrice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 공급자 식별자 (openai, anthropic 등) */
    @Column(name = "provider", nullable = false, length = 100)
    private String provider;

    /** 모델 식별자 (gpt-4o, claude-3-5-sonnet 등) */
    @Column(name = "model", nullable = false, length = 200)
    private String model;

    /** 입력 토큰 1,000개당 USD 단가 */
    @Column(name = "input_price_per_1k", nullable = false, precision = 18, scale = 6)
    private BigDecimal inputPricePer1k;

    /** 출력 토큰 1,000개당 USD 단가 */
    @Column(name = "output_price_per_1k", nullable = false, precision = 18, scale = 6)
    private BigDecimal outputPricePer1k;

    /** 통화 코드 */
    @Column(name = "currency", nullable = false, length = 10)
    private String currency = "USD";

    /** 해당 단가 유효 시작 시각 */
    @Column(name = "effective_from", nullable = false, columnDefinition = "timestamptz")
    private OffsetDateTime effectiveFrom;

    @Column(name = "created_at", nullable = false, updatable = false,
            columnDefinition = "timestamptz")
    private OffsetDateTime createdAt = OffsetDateTime.now();

    protected ModelPrice() {}

    public ModelPrice(String provider, String model,
                      BigDecimal inputPricePer1k, BigDecimal outputPricePer1k,
                      String currency, OffsetDateTime effectiveFrom) {
        this.provider = provider;
        this.model = model;
        this.inputPricePer1k = inputPricePer1k;
        this.outputPricePer1k = outputPricePer1k;
        this.currency = currency;
        this.effectiveFrom = effectiveFrom;
    }

    public Long getId() { return id; }
    public String getProvider() { return provider; }
    public String getModel() { return model; }
    public BigDecimal getInputPricePer1k() { return inputPricePer1k; }
    public BigDecimal getOutputPricePer1k() { return outputPricePer1k; }
    public String getCurrency() { return currency; }
    public OffsetDateTime getEffectiveFrom() { return effectiveFrom; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
}
