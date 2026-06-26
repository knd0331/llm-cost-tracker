package com.tokenledger.budget;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link BudgetRequest} Bean Validation 단위 테스트.
 *
 * <p>period 는 DAILY/WEEKLY/MONTHLY/YEARLY 4가지만 허용해야 한다.
 * 컨트롤러에서 @Valid 위반은 {@code MethodArgumentNotValidException} → 400 으로 변환된다.
 */
class BudgetRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void initValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        if (factory != null) {
            factory.close();
        }
    }

    private BudgetRequest withPeriod(String period) {
        return new BudgetRequest("GLOBAL", null, period, new BigDecimal("100.000000"), "USD");
    }

    @Test
    @DisplayName("period — DAILY/WEEKLY/MONTHLY/YEARLY 4가지는 모두 통과한다")
    void validPeriods_pass() {
        for (String p : new String[]{"DAILY", "WEEKLY", "MONTHLY", "YEARLY"}) {
            Set<ConstraintViolation<BudgetRequest>> violations = validator.validate(withPeriod(p));
            assertThat(violations)
                    .as("period=%s 는 유효해야 한다", p)
                    .isEmpty();
        }
    }

    @Test
    @DisplayName("period — 알 수 없는 값(HOURLY)은 위반을 발생시킨다 (→ 400)")
    void unknownPeriod_violation() {
        Set<ConstraintViolation<BudgetRequest>> violations = validator.validate(withPeriod("HOURLY"));
        assertThat(violations)
                .anyMatch(v -> v.getPropertyPath().toString().equals("period"));
    }

    @Test
    @DisplayName("period — 빈 문자열은 위반을 발생시킨다")
    void blankPeriod_violation() {
        Set<ConstraintViolation<BudgetRequest>> violations = validator.validate(withPeriod(""));
        assertThat(violations)
                .anyMatch(v -> v.getPropertyPath().toString().equals("period"));
    }
}
