package com.tokenledger.pricing;

/**
 * 외부 단가 카탈로그 동기화 중 발생한 오류(네트워크/파싱 등)를 나타내는 도메인 예외.
 */
public class ModelPriceSyncException extends RuntimeException {

    public ModelPriceSyncException(String message) {
        super(message);
    }

    public ModelPriceSyncException(String message, Throwable cause) {
        super(message, cause);
    }
}
