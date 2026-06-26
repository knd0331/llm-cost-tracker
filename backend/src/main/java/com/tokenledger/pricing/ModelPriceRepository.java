package com.tokenledger.pricing;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * ModelPrice 애그리게이트 루트 리포지토리.
 */
public interface ModelPriceRepository extends JpaRepository<ModelPrice, Long> {

    /**
     * 특정 시각 기준으로 가장 최근에 유효한 단가를 조회한다.
     * effective_from <= :at 중 가장 최신 레코드를 반환한다.
     */
    @Query("""
            SELECT mp FROM ModelPrice mp
            WHERE mp.provider = :provider
              AND mp.model = :model
              AND mp.effectiveFrom <= :at
            ORDER BY mp.effectiveFrom DESC
            LIMIT 1
            """)
    Optional<ModelPrice> findLatestPrice(
            @Param("provider") String provider,
            @Param("model") String model,
            @Param("at") OffsetDateTime at);

    /**
     * 모델별(provider+model) 가장 최근 단가만 반환한다.
     * 동기화가 가격 이력을 쌓으므로, 카탈로그 조회는 현재가 1건씩만 노출하고
     * 응답 크기를 (전체 이력이 아닌) 모델 수로 제한한다.
     */
    @Query("""
            SELECT mp FROM ModelPrice mp
            WHERE mp.effectiveFrom = (
                SELECT MAX(mp2.effectiveFrom) FROM ModelPrice mp2
                WHERE mp2.provider = mp.provider AND mp2.model = mp.model)
            ORDER BY mp.provider, mp.model
            """)
    List<ModelPrice> findLatestPerModel();
}
