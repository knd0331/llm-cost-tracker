package com.tokenledger.usage;

import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 일별 사용량 사전계산(rollup) 서비스.
 *
 * <p>raw {@code usage_event} 를 (UTC 일자, project_tag, model, api_key_id) 버킷으로 전체 재계산한다.
 * 갱신은 수집 경로와 디커플링되어 있다 — {@link UsageRollupScheduler}(야간 cron) 와
 * {@link UsageRollupStartupRunner}(기동 시) 만 이 서비스를 호출한다.
 * <b>수집 경로(UsageEventService)는 건드리지 않는다</b>: per-event incremental upsert 대신
 * 전체 재계산만 수행하므로 다음 재계산 전까지의 staleness 는 허용한다(디커플링 + 충돌 회피).
 *
 * <p><b>비용 규칙은 {@link UsageAggregationQueryService} 와 정합</b>:
 * total_cost 는 unpriced=false 행의 cost 합계만, total_input/total_output/event_count 는 전체 행을 집계한다.
 * 일자 버킷은 <b>UTC</b> 기준이다(forecast/anomaly 는 UTC-day 시계열로 동작).
 */
@Service
public class UsageRollupService {

    private static final Logger log = LoggerFactory.getLogger(UsageRollupService.class);

    // DELETE 후 INSERT...SELECT 로 전체를 재구성한다. NULLS NOT DISTINCT 유니크 제약 덕분에
    // NULL project_tag / api_key_id 도 단일 일별 버킷으로 collapse 된다.
    private static final String DELETE_ALL = "DELETE FROM usage_daily_rollup";

    private static final String INSERT_FROM_EVENTS = """
            INSERT INTO usage_daily_rollup
                (usage_date, project_tag, model, api_key_id,
                 total_cost, total_input, total_output, event_count)
            SELECT (occurred_at AT TIME ZONE 'UTC')::date,
                   project_tag,
                   model,
                   api_key_id,
                   COALESCE(SUM(CASE WHEN unpriced = false THEN cost ELSE 0 END), 0),
                   COALESCE(SUM(input_tokens), 0),
                   COALESCE(SUM(output_tokens), 0),
                   COUNT(*)
            FROM usage_event
            GROUP BY 1, 2, 3, 4
            """;

    private final EntityManager entityManager;

    public UsageRollupService(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /**
     * 전체 재계산(full rebuild). 멱등하다 — DELETE 후 INSERT...SELECT 로 매번 동일 결과를 만든다.
     *
     * @return 삽입된 rollup 행 수
     */
    @Transactional
    public int recomputeAll() {
        entityManager.createNativeQuery(DELETE_ALL).executeUpdate();
        int inserted = entityManager.createNativeQuery(INSERT_FROM_EVENTS).executeUpdate();
        log.info("[Rollup] usage_daily_rollup 전체 재계산 완료: {} 행", inserted);
        return inserted;
    }
}
