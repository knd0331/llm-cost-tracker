-- ── V5: 일별 사용량 집계 사전계산 테이블(rollup substrate) ─────────────────
-- ①예측(forecast) / ②이상탐지(anomaly) 가 raw usage_event 를 매번 스캔하지 않고
-- 이 사전계산 테이블을 읽도록 한다. 갱신은 수집 경로와 디커플링되어
-- 스케줄(야간) + 애플리케이션 기동 시 전체 재계산(full recompute)으로만 이뤄진다.
-- 다음 재계산 전까지의 staleness 는 허용한다(수집 경로 incremental upsert 미사용).
--
-- 비용 규칙은 UsageAggregationQueryService 와 정합:
--   total_cost   → unpriced=false 인 행의 cost 합계만
--   total_input/total_output/event_count → 전체 행 집계
-- 일자 버킷팅은 UTC 기준(forecast/anomaly 는 UTC-day 시계열로 동작).
CREATE TABLE usage_daily_rollup (
    id           BIGINT        GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    usage_date   DATE          NOT NULL,
    project_tag  VARCHAR(100),
    model        VARCHAR(200)  NOT NULL,
    api_key_id   BIGINT,
    total_cost   DECIMAL(18,6) NOT NULL DEFAULT 0,
    total_input  BIGINT        NOT NULL DEFAULT 0,
    total_output BIGINT        NOT NULL DEFAULT 0,
    event_count  BIGINT        NOT NULL DEFAULT 0,
    -- NULLS NOT DISTINCT(Postgres 15+/16): NULL project_tag / api_key_id 를
    -- 단일 일별 버킷으로 collapse 하여 (usage_date, project_tag, model, api_key_id) 가 유니크.
    CONSTRAINT uq_usage_daily_rollup
        UNIQUE NULLS NOT DISTINCT (usage_date, project_tag, model, api_key_id)
);

CREATE INDEX idx_usage_daily_rollup_date ON usage_daily_rollup (usage_date);
