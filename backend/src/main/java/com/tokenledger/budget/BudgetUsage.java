package com.tokenledger.budget;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 예산 기간별 누적 사용량 엔티티.
 * budget_usage 테이블에 매핑된다.
 * 비용 누적은 UPSERT … ON CONFLICT … RETURNING 단일 SQL 로 원자적으로 처리된다 (lost-update 방지).
 */
@Entity
@Table(name = "budget_usage")
public class BudgetUsage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 소속 예산 */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "budget_id", nullable = false)
    private Budget budget;

    /** 해당 예산 기간 시작 시각 */
    @Column(name = "period_start", nullable = false, columnDefinition = "timestamptz")
    private OffsetDateTime periodStart;

    /** 기간 내 누적 USD 비용 */
    @Column(name = "accumulated_cost", nullable = false, precision = 18, scale = 6)
    private BigDecimal accumulatedCost = BigDecimal.ZERO;

    @Column(name = "updated_at", nullable = false, columnDefinition = "timestamptz")
    private OffsetDateTime updatedAt = OffsetDateTime.now();

    protected BudgetUsage() {}

    public BudgetUsage(Budget budget, OffsetDateTime periodStart) {
        this.budget = budget;
        this.periodStart = periodStart;
    }

    public Long getId() { return id; }
    public Budget getBudget() { return budget; }
    public OffsetDateTime getPeriodStart() { return periodStart; }
    public BigDecimal getAccumulatedCost() { return accumulatedCost; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }

    @PreUpdate
    void onUpdate() { this.updatedAt = OffsetDateTime.now(); }
}
