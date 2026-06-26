package com.tokenledger.usage;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * POST /usage-events 요청 DTO.
 * record 타입으로 불변성을 보장한다.
 */
public record UsageEventRequest(

        /** 클라이언트 제공 멱등 키 — 필수 */
        @NotBlank(message = "eventId is required")
        String eventId,

        /** 공급자 식별자 (openai, anthropic 등) — 필수 */
        @NotBlank(message = "provider is required")
        String provider,

        /** 모델 식별자 — 필수 */
        @NotBlank(message = "model is required")
        String model,

        /** 입력 토큰 수 — 0 이상 */
        @NotNull(message = "inputTokens is required")
        @Min(value = 0, message = "inputTokens must be >= 0")
        Long inputTokens,

        /** 출력 토큰 수 — 0 이상 */
        @NotNull(message = "outputTokens is required")
        @Min(value = 0, message = "outputTokens must be >= 0")
        Long outputTokens,

        /** 프로젝트/테넌트 식별자 (선택) */
        String projectTag,

        /** 실제 호출 발생 시각 — 미래 시각 불가 */
        @NotNull(message = "occurredAt is required")
        OffsetDateTime occurredAt,

        /** 클라이언트 제공 비용 오버라이드 (선택) */
        BigDecimal costOverride
) {}
