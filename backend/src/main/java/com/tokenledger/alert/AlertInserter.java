package com.tokenledger.alert;

import com.tokenledger.budget.Budget;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

/**
 * Alert 단건 삽입 전담 컴포넌트 — JDBC 직접 사용.
 *
 * <p>JPA/Hibernate 를 통한 알림 삽입은 UNIQUE 위반 시 EntityManager 세션을
 * 오염시켜 외부 트랜잭션에 UnexpectedRollbackException 을 유발할 수 있다.
 * ON CONFLICT DO NOTHING 을 사용하는 JDBC 직접 삽입은 예외를 발생시키지 않고
 * 중복을 조용히 무시하므로 정확히-1회 보장을 가장 안전하게 구현한다.
 *
 * <p>정확히-1회 보장:
 * UNIQUE(budget_id, period_start, level) 제약 + ON CONFLICT DO NOTHING 으로
 * 동시 요청에서도 알림은 레벨당 1건만 삽입된다.
 */
@Component
public class AlertInserter {

    private static final String INSERT_SQL = """
            INSERT INTO alert (budget_id, period_start, level, fired_at)
            VALUES (?, ?, ?, NOW())
            ON CONFLICT ON CONSTRAINT uq_alert_budget_period_level DO NOTHING
            """;

    private final JdbcTemplate jdbcTemplate;

    public AlertInserter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 알림을 삽입한다. UNIQUE 충돌 시 조용히 무시한다 (정확히-1회 보장).
     *
     * @param budget      알림 대상 예산
     * @param periodStart 예산 주기별 기간 시작 시각 (UTC) — 누적과 동일 키
     * @param level       알림 레벨 (WARN | CRITICAL)
     */
    @Transactional
    public void tryInsert(Budget budget, OffsetDateTime periodStart, String level) {
        jdbcTemplate.update(INSERT_SQL, budget.getId(), periodStart, level);
    }
}
