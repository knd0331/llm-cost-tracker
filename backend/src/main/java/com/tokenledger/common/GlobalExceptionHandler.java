package com.tokenledger.common;

import com.tokenledger.budget.BudgetNotFoundException;
import com.tokenledger.budget.DuplicateActiveBudgetException;
import com.tokenledger.usage.OccurredAtFutureException;
import com.tokenledger.usage.UsageAggregationInvalidParamException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 전역 예외 핸들러.
 * 모든 검증 오류와 도메인 예외를 일관된 오류 봉투 형식으로 반환한다.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 오류 응답 봉투.
     *
     * @param timestamp  오류 발생 시각
     * @param status     HTTP 상태 코드
     * @param error      오류 유형
     * @param message    요약 메시지
     * @param fieldErrors 필드별 검증 오류 목록 (검증 오류가 없으면 빈 리스트)
     */
    public record ErrorResponse(
            OffsetDateTime timestamp,
            int status,
            String error,
            String message,
            List<FieldError> fieldErrors
    ) {}

    /**
     * 필드 검증 오류 항목.
     */
    public record FieldError(String field, String message) {}

    /**
     * Jakarta Validation 오류(@Valid) — 400 Bad Request.
     * 모든 필드 오류를 수집하여 반환한다.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidationErrors(MethodArgumentNotValidException ex) {
        List<FieldError> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> new FieldError(fe.getField(), fe.getDefaultMessage()))
                .toList();

        ErrorResponse body = new ErrorResponse(
                OffsetDateTime.now(),
                HttpStatus.BAD_REQUEST.value(),
                "Validation Failed",
                "요청 필드 검증에 실패했습니다.",
                fieldErrors
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    /**
     * occurredAt 미래 시각 오류 — 400 Bad Request.
     */
    @ExceptionHandler(OccurredAtFutureException.class)
    public ResponseEntity<ErrorResponse> handleOccurredAtFuture(OccurredAtFutureException ex) {
        ErrorResponse body = new ErrorResponse(
                OffsetDateTime.now(),
                HttpStatus.BAD_REQUEST.value(),
                "Validation Failed",
                ex.getMessage(),
                List.of(new FieldError("occurredAt", ex.getMessage()))
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    /**
     * 집계 조회 파라미터 검증 오류 — 400 Bad Request.
     */
    @ExceptionHandler(UsageAggregationInvalidParamException.class)
    public ResponseEntity<ErrorResponse> handleAggregationInvalidParam(
            UsageAggregationInvalidParamException ex) {
        ErrorResponse body = new ErrorResponse(
                OffsetDateTime.now(),
                HttpStatus.BAD_REQUEST.value(),
                "Validation Failed",
                ex.getMessage(),
                List.of(new FieldError(ex.getField(), ex.getMessage()))
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    /**
     * 예산을 찾을 수 없음 — 404 Not Found.
     */
    @ExceptionHandler(BudgetNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleBudgetNotFound(BudgetNotFoundException ex) {
        ErrorResponse body = new ErrorResponse(
                OffsetDateTime.now(),
                HttpStatus.NOT_FOUND.value(),
                "Not Found",
                ex.getMessage(),
                List.of()
        );
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    /**
     * 활성 예산 중복 — 409 Conflict.
     */
    @ExceptionHandler(DuplicateActiveBudgetException.class)
    public ResponseEntity<ErrorResponse> handleDuplicateActiveBudget(
            DuplicateActiveBudgetException ex) {
        ErrorResponse body = new ErrorResponse(
                OffsetDateTime.now(),
                HttpStatus.CONFLICT.value(),
                "Conflict",
                ex.getMessage(),
                List.of()
        );
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }
}
