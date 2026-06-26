package com.tokenledger.alert;

import java.time.OffsetDateTime;

/**
 * Alert 응답 DTO.
 * record 타입으로 불변성을 보장한다.
 */
public record AlertResponse(
        Long id,
        Long budgetId,
        OffsetDateTime periodStart,
        String level,
        OffsetDateTime firedAt
) {
    /** 엔티티로부터 응답 DTO 를 생성한다. */
    public static AlertResponse from(Alert alert) {
        return new AlertResponse(
                alert.getId(),
                alert.getBudget().getId(),
                alert.getPeriodStart(),
                alert.getLevel(),
                alert.getFiredAt()
        );
    }
}
