package com.tokenledger.budget;

/**
 * 동일 (scope, projectTag, period) 활성 예산이 이미 존재할 때 던지는 도메인 예외.
 * GlobalExceptionHandler 가 409 Conflict 로 변환한다.
 */
public class DuplicateActiveBudgetException extends RuntimeException {

    public DuplicateActiveBudgetException(String scope, String projectTag, String period) {
        super("Active budget already exists: scope=%s, projectTag=%s, period=%s"
                .formatted(scope, projectTag, period));
    }
}
