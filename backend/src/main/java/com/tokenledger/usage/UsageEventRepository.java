package com.tokenledger.usage;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * UsageEvent 애그리게이트 루트 리포지토리.
 *
 * <p>집계 쿼리(GET /usage)는 다차원 동적 그룹핑과 timezone 버킷팅을 위해
 * {@link UsageAggregationQueryService} 에서 EntityManager 기반 네이티브 SQL 로 처리한다.
 * 여기에는 멱등 조회와 이벤트 목록 페이지네이션 파인더만 둔다.
 */
public interface UsageEventRepository extends JpaRepository<UsageEvent, Long> {

    /** 멱등 키로 기존 이벤트 조회 */
    Optional<UsageEvent> findByEventId(String eventId);

    /**
     * 이벤트 목록 페이지네이션 조회.
     * 기본 정렬: occurred_at DESC (Pageable 로 재정의 가능).
     *
     * <p>주의: JPQL에서 null 파라미터 타입 추론 실패를 피하기 위해
     * 컨트롤러에서 null인 경우 전용 파인더로 분기한다.
     * (Hibernate + PostgreSQL JDBC 드라이버는 untyped null 파라미터를 거부한다)
     */
    Page<UsageEvent> findByProjectTagAndOccurredAtBetween(
            String projectTag, OffsetDateTime from, OffsetDateTime to, Pageable pageable);

    Page<UsageEvent> findByProjectTag(String projectTag, Pageable pageable);

    Page<UsageEvent> findByOccurredAtBetween(
            OffsetDateTime from, OffsetDateTime to, Pageable pageable);
}
