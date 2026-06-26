-- =============================================
-- V2 도메인 스키마 마이그레이션
-- 모든 도메인 테이블, 인덱스, 제약 조건을 생성한다.
-- =============================================

-- ── app_user: 인증 사용자 ─────────────────────────────────────────────────
CREATE TABLE app_user (
    id            BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email         VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(50)  NOT NULL DEFAULT 'VIEWER',  -- ADMIN | VIEWER
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_app_user_email UNIQUE (email)
);

-- ── api_key: 수집 클라이언트 인증 키 ─────────────────────────────────────
CREATE TABLE api_key (
    id         BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    label      VARCHAR(100) NOT NULL,
    key_hash   VARCHAR(255) NOT NULL,  -- SHA-256 해시 저장, 원문 불보관
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_api_key_key_hash UNIQUE (key_hash)
);

-- ── model_price: LLM 모델 토큰 단가 카탈로그 ─────────────────────────────
CREATE TABLE model_price (
    id                   BIGINT         GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    provider             VARCHAR(100)   NOT NULL,  -- openai, anthropic 등
    model                VARCHAR(200)   NOT NULL,  -- gpt-4o, claude-3-5-sonnet 등
    input_price_per_1k   DECIMAL(18, 6) NOT NULL,  -- 입력 토큰 1,000개당 USD
    output_price_per_1k  DECIMAL(18, 6) NOT NULL,  -- 출력 토큰 1,000개당 USD
    currency             VARCHAR(10)    NOT NULL DEFAULT 'USD',
    effective_from       TIMESTAMPTZ    NOT NULL,  -- 해당 단가 유효 시작 시각
    created_at           TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_model_price_provider_model_from UNIQUE (provider, model, effective_from)
);

-- ── usage_event: LLM API 호출 이벤트 (수집 단위) ─────────────────────────
CREATE TABLE usage_event (
    id            BIGINT         GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id      VARCHAR(255)   NOT NULL,          -- 클라이언트 제공 멱등 키
    provider      VARCHAR(100)   NOT NULL,
    model         VARCHAR(200)   NOT NULL,
    input_tokens  BIGINT         NOT NULL DEFAULT 0,
    output_tokens BIGINT         NOT NULL DEFAULT 0,
    cost          DECIMAL(18, 6) NOT NULL DEFAULT 0, -- 산정된 USD 비용
    unpriced      BOOLEAN        NOT NULL DEFAULT FALSE, -- 단가 없이 저장된 경우
    project_tag   VARCHAR(100),                      -- 프로젝트/테넌트 식별자 (NULL 가능)
    occurred_at   TIMESTAMPTZ    NOT NULL,           -- 실제 호출 발생 시각
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_usage_event_event_id UNIQUE (event_id)
);

-- usage_event 조회 최적화 인덱스
CREATE INDEX idx_usage_event_project_tag_occurred_at
    ON usage_event (project_tag, occurred_at);

CREATE INDEX idx_usage_event_model_occurred_at
    ON usage_event (model, occurred_at);

-- ── budget: 예산 정의 ─────────────────────────────────────────────────────
CREATE TABLE budget (
    id           BIGINT         GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    scope        VARCHAR(50)    NOT NULL,  -- GLOBAL | PROJECT
    project_tag  VARCHAR(100),             -- scope=PROJECT 일 때 필수
    period       VARCHAR(20)    NOT NULL,  -- DAILY | WEEKLY | MONTHLY
    limit_amount DECIMAL(18, 6) NOT NULL,  -- 예산 한도 (USD)
    currency     VARCHAR(10)    NOT NULL DEFAULT 'USD',
    active       BOOLEAN        NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at   TIMESTAMPTZ    NOT NULL DEFAULT NOW()
);

-- 활성 예산 중복 방지: (scope, project_tag, period) 조합으로 활성 예산 1개 제한
CREATE UNIQUE INDEX uq_budget_active_scope_project_period
    ON budget (scope, COALESCE(project_tag, ''), period)
    WHERE active = TRUE;

-- ── budget_usage: 예산 누적 사용량 (원자적 갱신 대상) ────────────────────
CREATE TABLE budget_usage (
    id               BIGINT         GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    budget_id        BIGINT         NOT NULL REFERENCES budget (id) ON DELETE CASCADE,
    period_start     TIMESTAMPTZ    NOT NULL,  -- 해당 예산 기간 시작 시각
    accumulated_cost DECIMAL(18, 6) NOT NULL DEFAULT 0,
    updated_at       TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_budget_usage_budget_period UNIQUE (budget_id, period_start)
);

-- ── alert: 예산 임계 도달 알림 (정확히-1회 보장용 유니크 제약) ──────────
CREATE TABLE alert (
    id           BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    budget_id    BIGINT       NOT NULL REFERENCES budget (id) ON DELETE CASCADE,
    period_start TIMESTAMPTZ  NOT NULL,
    level        VARCHAR(20)  NOT NULL,  -- WARN | CRITICAL
    fired_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_alert_budget_period_level UNIQUE (budget_id, period_start, level)
);
