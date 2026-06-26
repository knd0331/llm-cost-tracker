package com.tokenledger.alert;

import com.tokenledger.budget.Budget;
import jakarta.persistence.*;
import java.time.OffsetDateTime;

/**
 * 예산 임계 도달 알림 엔티티.
 * alert 테이블에 매핑된다.
 * (budget_id, period_start, level) 유니크 제약으로 정확히-1회 보장.
 */
@Entity
@Table(name = "alert")
public class Alert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 알림이 발생한 예산 */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "budget_id", nullable = false)
    private Budget budget;

    /** 알림이 발생한 예산 기간 시작 시각 */
    @Column(name = "period_start", nullable = false, columnDefinition = "timestamptz")
    private OffsetDateTime periodStart;

    /** 임계 레벨: WARN | CRITICAL */
    @Column(name = "level", nullable = false, length = 20)
    private String level;

    /** 알림 발생 시각 */
    @Column(name = "fired_at", nullable = false, updatable = false,
            columnDefinition = "timestamptz")
    private OffsetDateTime firedAt = OffsetDateTime.now();

    protected Alert() {}

    public Alert(Budget budget, OffsetDateTime periodStart, String level) {
        this.budget = budget;
        this.periodStart = periodStart;
        this.level = level;
    }

    public Long getId() { return id; }
    public Budget getBudget() { return budget; }
    public OffsetDateTime getPeriodStart() { return periodStart; }
    public String getLevel() { return level; }
    public OffsetDateTime getFiredAt() { return firedAt; }
}
