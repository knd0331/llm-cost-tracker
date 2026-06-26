package com.tokenledger.budget;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Budget 응답 DTO.
 * record 타입으로 불변성을 보장한다.
 */
public record BudgetResponse(
        Long id,
        String scope,
        String projectTag,
        String period,
        BigDecimal limitAmount,
        String currency,
        boolean active,
        BigDecimal accumulatedCost,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
    /**
     * 엔티티로부터 응답 DTO 를 생성한다.
     * 현재 기간 누적 사용액을 함께 노출하여 대시보드 게이지가 알림과 동일한 값을 쓰도록 한다.
     */
    public static BudgetResponse from(Budget budget, BigDecimal accumulatedCost) {
        return new BudgetResponse(
                budget.getId(),
                budget.getScope(),
                budget.getProjectTag(),
                budget.getPeriod(),
                budget.getLimitAmount(),
                budget.getCurrency(),
                budget.isActive(),
                accumulatedCost,
                budget.getCreatedAt(),
                budget.getUpdatedAt()
        );
    }

    /** 누적 사용액 정보 없이 생성한다 (신규 예산 — 누적 0). */
    public static BudgetResponse from(Budget budget) {
        return from(budget, BigDecimal.ZERO);
    }
}
