package com.tokenledger.budget;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * BudgetUsage 리포지토리.
 */
public interface BudgetUsageRepository extends JpaRepository<BudgetUsage, Long> {

    Optional<BudgetUsage> findByBudgetIdAndPeriodStart(Long budgetId, OffsetDateTime periodStart);
}
