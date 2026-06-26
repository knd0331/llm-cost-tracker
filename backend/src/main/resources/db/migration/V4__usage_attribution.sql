-- ── V4: 사용량 이벤트 → API 키 귀속(attribution) ─────────────────────────
-- usage_event 에 api_key_id 컬럼을 추가하여 어떤 API 키(=어떤 사용자)가
-- 비용을 발생시켰는지 추적할 수 있게 한다.
-- nullable: 기존(legacy) 이벤트는 NULL 을 유지한다. 추가적(additive)이며 안전한 변경.
ALTER TABLE usage_event ADD COLUMN api_key_id BIGINT REFERENCES api_key(id);

-- api 키별 기간 조회 최적화 인덱스
CREATE INDEX idx_usage_event_api_key_occurred ON usage_event (api_key_id, occurred_at);
