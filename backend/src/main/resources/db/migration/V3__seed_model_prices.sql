-- ── V3: 모델 단가 베이스라인 시드 ────────────────────────────────────────
-- 빈 DB에서도 비용 산정이 즉시 동작하도록 주요 모델 단가를 선적재한다.
-- 단가 단위: 1,000 토큰당 USD (= LiteLLM 토큰당 단가 × 1000).
-- provider/model 문자열은 LiteLLM(model_prices_and_context_window.json) 키와 정합 →
-- 자동 동기화(ModelPriceSyncService)가 같은 행을 갱신하며 중복 카탈로그가 생기지 않는다.
-- effective_from 은 과거 기준값. 이후 동기화는 가격이 바뀐 모델만 더 최신 effective_from 으로 추가(이력 보존)한다.
INSERT INTO model_price (provider, model, input_price_per_1k, output_price_per_1k, currency, effective_from)
VALUES
    -- OpenAI
    ('openai',    'gpt-4o',                       0.002500, 0.010000, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('openai',    'gpt-4o-mini',                  0.000150, 0.000600, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('openai',    'gpt-4-turbo',                  0.010000, 0.030000, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('openai',    'gpt-3.5-turbo',                0.000500, 0.001500, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    -- Anthropic
    ('anthropic', 'claude-3-5-sonnet-20241022',   0.003000, 0.015000, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('anthropic', 'claude-3-7-sonnet-20250219',   0.003000, 0.015000, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('anthropic', 'claude-sonnet-4-20250514',     0.003000, 0.015000, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('anthropic', 'claude-3-5-haiku-20241022',    0.000800, 0.004000, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('anthropic', 'claude-3-opus-20240229',       0.015000, 0.075000, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00'),
    ('anthropic', 'claude-3-haiku-20240307',      0.000250, 0.001250, 'USD', TIMESTAMPTZ '2025-06-01 00:00:00+00')
ON CONFLICT (provider, model, effective_from) DO NOTHING;
