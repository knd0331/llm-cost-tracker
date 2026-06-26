package com.tokenledger.usage;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * POST /usage-events 응답 DTO.
 * record 타입으로 불변성을 보장한다.
 */
public record UsageEventResponse(
        Long id,
        String eventId,
        String provider,
        String model,
        long inputTokens,
        long outputTokens,
        BigDecimal cost,
        boolean unpriced,
        String projectTag,
        OffsetDateTime occurredAt,
        OffsetDateTime createdAt
) {
    /** 엔티티로부터 응답 DTO를 생성한다. */
    public static UsageEventResponse from(UsageEvent event) {
        return new UsageEventResponse(
                event.getId(),
                event.getEventId(),
                event.getProvider(),
                event.getModel(),
                event.getInputTokens(),
                event.getOutputTokens(),
                event.getCost(),
                event.isUnpriced(),
                event.getProjectTag(),
                event.getOccurredAt(),
                event.getCreatedAt()
        );
    }
}
