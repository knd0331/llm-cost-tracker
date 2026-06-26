package com.tokenledger.budget;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * BudgetUsage 원자적 UPSERT 전용 JDBC 리포지토리.
 *
 * <p>Spring Data JPA 의 @Modifying 은 RETURNING 절 스칼라 반환을 지원하지 않는다.
 * JdbcTemplate 을 사용하여 단일 SQL 문으로 UPSERT + RETURNING 을 수행한다.
 *
 * <p>UPSERT SQL:
 * <pre>
 * INSERT INTO budget_usage (budget_id, period_start, accumulated_cost, updated_at)
 * VALUES (?, ?, ?, NOW())
 * ON CONFLICT (budget_id, period_start)
 * DO UPDATE SET
 *     accumulated_cost = budget_usage.accumulated_cost + EXCLUDED.accumulated_cost,
 *     updated_at       = NOW()
 * RETURNING accumulated_cost
 * </pre>
 *
 * <p>이 단일 SQL 이 원자적으로 실행되므로 동시 요청에서 lost update 가 발생하지 않는다.
 * 기간 경계(period_start)는 예산 주기(DAILY/WEEKLY/MONTHLY/YEARLY)별 시작 00:00:00Z 로
 * 정규화되어 전달된다.
 */
@Repository
public class BudgetUsageJdbcRepository {

    private static final String UPSERT_SQL = """
            INSERT INTO budget_usage (budget_id, period_start, accumulated_cost, updated_at)
            VALUES (?, ?, ?, NOW())
            ON CONFLICT (budget_id, period_start)
            DO UPDATE SET
                accumulated_cost = budget_usage.accumulated_cost + EXCLUDED.accumulated_cost,
                updated_at       = NOW()
            RETURNING accumulated_cost
            """;

    private final JdbcTemplate jdbcTemplate;

    public BudgetUsageJdbcRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 원자적 UPSERT 를 실행하고 갱신 후 총 accumulated_cost 를 반환한다.
     *
     * @param budgetId    예산 ID
     * @param periodStart 예산 주기별 기간 시작 시각 (UTC, 00:00:00Z)
     * @param cost        이번 이벤트 비용
     * @return 갱신 후 accumulated_cost 합계
     */
    public BigDecimal upsertAndReturnTotal(Long budgetId,
                                           OffsetDateTime periodStart,
                                           BigDecimal cost) {
        return jdbcTemplate.queryForObject(
                UPSERT_SQL,
                BigDecimal.class,
                budgetId,
                periodStart,
                cost
        );
    }
}
