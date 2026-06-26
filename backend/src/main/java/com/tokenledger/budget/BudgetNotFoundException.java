package com.tokenledger.budget;

/**
 * 요청한 예산을 찾을 수 없을 때 던지는 도메인 예외.
 * GlobalExceptionHandler 가 404 로 변환한다.
 */
public class BudgetNotFoundException extends RuntimeException {

    public BudgetNotFoundException(Long id) {
        super("Budget not found: id=" + id);
    }
}
