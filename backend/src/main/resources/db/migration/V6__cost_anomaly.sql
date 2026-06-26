-- ── V6: 비용 이상치(cost anomaly) 영속 테이블 ─────────────────────────────
-- 기능 ② 이상탐지: usage_daily_rollup(UTC-day 버킷)의 일별 시계열에서
-- 스코프별(GLOBAL | PROJECT | MODEL) trailing-window z-score 를 계산하여
-- 통계적으로 극단적인 비용 급등(positive spike)만 플래그한다. ML 이 아니라
-- 설명 가능한 통계(평균/표본표준편차/z-score)이며, 예산/예측이 놓치는
-- 서브시리즈 급등(예: 한 프로젝트/모델이 하룻밤 6배 — GLOBAL 은 한도 이내)을 잡는다.
--
-- 갱신은 수집 경로와 디커플링: AnomalyDetectionService.detectAll() 이 rollup 을 읽어
-- INSERT ... ON CONFLICT (usage_date, scope, scope_key) DO UPDATE 로 멱등 UPSERT 한다.
-- 재실행해도 중복이 쌓이지 않고 동일 키는 최신 관측치로 갱신된다.
CREATE TABLE cost_anomaly (
    id           BIGINT        GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    usage_date   DATE          NOT NULL,
    scope        VARCHAR(50)   NOT NULL,   -- GLOBAL | PROJECT | MODEL
    scope_key    VARCHAR(200),             -- project_tag 또는 model; GLOBAL 은 NULL
    observed     DECIMAL(18,6) NOT NULL,   -- 해당 일자의 비용
    baseline     DECIMAL(18,6) NOT NULL,   -- trailing-window 평균
    z_score      DECIMAL(10,4) NOT NULL,
    detected_at  TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    -- NULLS NOT DISTINCT(Postgres 15+/16): GLOBAL(scope_key=NULL)도 단일 키로 collapse 하여
    -- (usage_date, scope, scope_key) 가 유니크 — UPSERT 충돌 타깃이 된다.
    CONSTRAINT uq_cost_anomaly UNIQUE NULLS NOT DISTINCT (usage_date, scope, scope_key)
);

CREATE INDEX idx_cost_anomaly_date ON cost_anomaly (usage_date);
