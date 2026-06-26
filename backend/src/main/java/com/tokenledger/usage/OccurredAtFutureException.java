package com.tokenledger.usage;

/**
 * occurredAt 이 미래 시각일 때 발생하는 예외.
 */
public class OccurredAtFutureException extends RuntimeException {
    public OccurredAtFutureException(String message) {
        super(message);
    }
}
