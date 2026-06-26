package com.tokenledger.alert;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Alert 애그리게이트 루트 리포지토리.
 */
public interface AlertRepository extends JpaRepository<Alert, Long> {

    /** 예산 기간 + 레벨로 중복 알림 체크 (정확히-1회 보장용) */
    Optional<Alert> findByBudgetIdAndPeriodStartAndLevel(
            Long budgetId, OffsetDateTime periodStart, String level);

    List<Alert> findAllByBudgetIdOrderByFiredAtDesc(Long budgetId);

    /** 전체 알림 목록 최신순 조회 (GET /alerts 용) */
    List<Alert> findAllByOrderByFiredAtDesc();
}
