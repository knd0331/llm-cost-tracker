package com.tokenledger.budget;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;

/**
 * POST /budgets 요청 DTO.
 * record 타입으로 불변성을 보장한다.
 */
public record BudgetRequest(

        /** 예산 범위 — GLOBAL | PROJECT */
        @NotBlank(message = "scope is required")
        String scope,

        /** 프로젝트 식별자 (scope=PROJECT 일 때 사용) */
        String projectTag,

        /** 예산 주기 — DAILY | WEEKLY | MONTHLY | YEARLY */
        @NotBlank(message = "period is required")
        @Pattern(regexp = "DAILY|WEEKLY|MONTHLY|YEARLY",
                message = "period must be one of DAILY, WEEKLY, MONTHLY, YEARLY")
        String period,

        /** 예산 한도 (USD) — 양수 필수 */
        @NotNull(message = "limitAmount is required")
        @DecimalMin(value = "0.000001", message = "limitAmount must be positive")
        BigDecimal limitAmount,

        /** 통화 코드 (기본값 USD) */
        String currency
) {}
