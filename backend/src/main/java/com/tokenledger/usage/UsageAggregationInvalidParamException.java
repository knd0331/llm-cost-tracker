package com.tokenledger.usage;

/**
 * 집계 조회 파라미터 검증 실패 예외.
 * 400 Bad Request 로 변환된다.
 */
public class UsageAggregationInvalidParamException extends RuntimeException {

    private final String field;

    public UsageAggregationInvalidParamException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
