package com.tokenledger.budget;

import java.math.BigDecimal;

/**
 * PATCH /budgets/{id} 요청 DTO.
 * null 필드는 변경하지 않는 부분 업데이트 패턴.
 */
public record BudgetPatchRequest(

        /** 변경할 예산 한도 (null 이면 변경 안 함) */
        BigDecimal limitAmount,

        /** 변경할 통화 코드 (null 이면 변경 안 함) */
        String currency
) {}
