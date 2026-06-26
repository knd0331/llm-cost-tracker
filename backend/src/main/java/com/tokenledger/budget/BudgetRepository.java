package com.tokenledger.budget;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Budget 애그리게이트 루트 리포지토리.
 */
public interface BudgetRepository extends JpaRepository<Budget, Long> {

    List<Budget> findAllByActiveTrue();

    Optional<Budget> findByScopeAndProjectTagAndPeriodAndActiveTrue(
            String scope, String projectTag, String period);

    /**
     * scope/projectTag 가 일치하는 모든 활성 예산을 주기(period) 무관하게 반환한다.
     * 누적 매칭에서 DAILY/WEEKLY/MONTHLY/YEARLY 를 모두 대상에 포함하기 위해 사용한다.
     */
    List<Budget> findByScopeAndProjectTagAndActiveTrue(String scope, String projectTag);
}
