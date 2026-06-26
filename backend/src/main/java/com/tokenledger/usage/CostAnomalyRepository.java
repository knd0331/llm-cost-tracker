package com.tokenledger.usage;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

/**
 * CostAnomaly 리포지토리.
 *
 * <p>GET /usage/anomalies 는 최신 급등을 먼저 보여주도록 usage_date 내림차순,
 * 동일 일자 내에서는 zScore 내림차순으로 조회한다.
 */
public interface CostAnomalyRepository extends JpaRepository<CostAnomaly, Long> {

    /**
     * 전체 이상치를 usage_date DESC, zScore DESC 순으로 조회한다 (피드 표시용).
     *
     * <p>파생 쿼리({@code findAllByOrderBy...ZScoreDesc})는 'z' 시작 camelCase 속성을
     * 경로로 잘못 파싱하므로 명시 JPQL 로 정렬 속성을 고정한다.
     */
    @Query("SELECT a FROM CostAnomaly a ORDER BY a.usageDate DESC, a.zScore DESC")
    List<CostAnomaly> findAllOrderByDateAndZScoreDesc();
}
