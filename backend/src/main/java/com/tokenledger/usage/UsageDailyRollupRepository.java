package com.tokenledger.usage;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

/**
 * UsageDailyRollup 리포지토리.
 *
 * <p>①예측 / ②이상탐지가 일자 범위의 사전계산 행을 시계열 순으로 읽도록
 * {@code usage_date ASC} 정렬 파인더를 제공한다.
 */
public interface UsageDailyRollupRepository extends JpaRepository<UsageDailyRollup, Long> {

    /** 일자 범위 [from, to] 의 rollup 행을 usage_date 오름차순으로 조회한다 (시계열 입력용). */
    List<UsageDailyRollup> findByUsageDateBetweenOrderByUsageDateAsc(LocalDate from, LocalDate to);
}
