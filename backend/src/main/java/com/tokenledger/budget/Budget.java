package com.tokenledger.budget;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 예산 정의 엔티티.
 * budget 테이블에 매핑된다.
 * 활성 예산은 (scope, project_tag, period) 조합으로 1개만 존재한다.
 * period 는 DAILY | WEEKLY | MONTHLY | YEARLY 4가지를 지원한다 ({@link BudgetPeriod}).
 */
@Entity
@Table(name = "budget")
public class Budget {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 예산 범위: GLOBAL | PROJECT */
    @Column(name = "scope", nullable = false, length = 50)
    private String scope;

    /** 프로젝트 식별자 (scope=PROJECT 일 때 필수, GLOBAL 일 때 null) */
    @Column(name = "project_tag", length = 100)
    private String projectTag;

    /** 예산 주기: DAILY | WEEKLY | MONTHLY | YEARLY */
    @Column(name = "period", nullable = false, length = 20)
    private String period;

    /** 예산 한도 (USD) */
    @Column(name = "limit_amount", nullable = false, precision = 18, scale = 6)
    private BigDecimal limitAmount;

    /** 통화 코드 */
    @Column(name = "currency", nullable = false, length = 10)
    private String currency = "USD";

    /** 활성화 여부 — false 면 비활성(소프트 삭제) */
    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false,
            columnDefinition = "timestamptz")
    private OffsetDateTime createdAt = OffsetDateTime.now();

    @Column(name = "updated_at", nullable = false, columnDefinition = "timestamptz")
    private OffsetDateTime updatedAt = OffsetDateTime.now();

    protected Budget() {}

    public Budget(String scope, String projectTag, String period,
                  BigDecimal limitAmount, String currency) {
        this.scope = scope;
        this.projectTag = projectTag;
        this.period = period;
        this.limitAmount = limitAmount;
        this.currency = currency;
    }

    public Long getId() { return id; }
    public String getScope() { return scope; }
    public String getProjectTag() { return projectTag; }
    public String getPeriod() { return period; }
    public BigDecimal getLimitAmount() { return limitAmount; }
    public String getCurrency() { return currency; }
    public boolean isActive() { return active; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }

    public void deactivate() {
        this.active = false;
        this.updatedAt = OffsetDateTime.now();
    }

    /** 예산 한도를 변경한다 (PATCH 용). */
    public void updateLimitAmount(BigDecimal limitAmount) {
        this.limitAmount = limitAmount;
        this.updatedAt = OffsetDateTime.now();
    }

    /** 통화 코드를 변경한다 (PATCH 용). */
    public void updateCurrency(String currency) {
        this.currency = currency;
        this.updatedAt = OffsetDateTime.now();
    }

    @PreUpdate
    void onUpdate() { this.updatedAt = OffsetDateTime.now(); }
}
