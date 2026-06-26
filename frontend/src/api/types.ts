// API 타입 정의 — 실제 백엔드 컨트롤러/DTO 기준 (PRD 추정값이 아님)

// ── 사용량 이벤트 ─────────────────────────────────────────────────
// 수집(POST /usage-events)은 X-Api-Key 서비스 전용이며 대시보드는 조회만 한다.
// 아래 타입은 수집 계약 문서화 용도로 유지한다.
export interface UsageEventRequest {
  eventId: string
  provider: string
  model: string
  inputTokens: number
  outputTokens: number
  projectTag?: string
  occurredAt: string // ISO-8601
  costOverride?: number
}

export interface UsageEventResponse {
  id: number
  eventId: string
  provider: string
  model: string
  inputTokens: number
  outputTokens: number
  cost: number | null
  unpriced: boolean
  projectTag: string | null
  occurredAt: string
  createdAt: string
}

// ── 집계 조회 ─────────────────────────────────────────────────────
// 시간 버킷 토큰 (백엔드 UsageAggregationGroupBy 의 day|week|month — 상호 배타)
export type TimeBucket = 'day' | 'week' | 'month'
// 단일 집계 차원 (백엔드 UsageAggregationGroupBy 와 1:1)
export type GroupByDimension = TimeBucket | 'model' | 'project' | 'apiKey' | 'user'
// 하위호환 별칭 (기존 단일 차원 호출부 유지)
export type GroupBy = GroupByDimension

export interface UsageQueryParams {
  from: string // YYYY-MM-DD (전송 시 KST 기준 ISO datetime 으로 변환)
  to: string   // YYYY-MM-DD
  // 단일 또는 콤마 결합 다차원 (예: 'day' · 'day,model' · 'project,model')
  groupBy?: string
  project?: string
  model?: string
  tz?: string
}

// 백엔드 UsageAggregationRow 와 1:1 대응.
// date / model / project / apiKey / user 는 선택된 차원만 채워지고, 그 외에는 null.
// apiKey / user 는 각각 api_key_id / app_user.id 의 문자열 표현이다.
// key 는 선택 차원 값을 '|' 로 결합한 합성 키(단일 차원이면 그 값)다.
export interface UsageAggregateRow {
  key: string
  date: string | null
  model: string | null
  project: string | null
  apiKey: string | null
  user: string | null
  totalCost: number
  inputTokens: number
  outputTokens: number
  eventCount: number
  unpricedCount: number
}

export type UsageResponse = UsageAggregateRow[]

// ── 예산 ──────────────────────────────────────────────────────────
export type BudgetScope = 'GLOBAL' | 'PROJECT'
// 백엔드 BudgetPeriod 와 1:1 — 일/주/월/연 주기를 지원한다.
export type BudgetPeriod = 'DAILY' | 'WEEKLY' | 'MONTHLY' | 'YEARLY'

export interface Budget {
  id: number
  scope: BudgetScope
  projectTag: string | null
  period: BudgetPeriod
  limitAmount: number
  currency: string
  active: boolean
  // 백엔드가 현재 기간(budget_usage) 누적값을 노출 — 알림과 동일 진실원천
  accumulatedCost: number
}

export interface BudgetCreateRequest {
  scope: BudgetScope
  projectTag?: string
  period: BudgetPeriod
  limitAmount: number
  currency: string
}

// 백엔드 BudgetPatchRequest 는 limitAmount / currency 만 지원한다.
// (활성/비활성 전환은 DELETE = 소프트 삭제로 처리)
export interface BudgetPatchRequest {
  limitAmount?: number
  currency?: string
}

// ── 예산 예측(burn-rate forecast) ─────────────────────────────────
// 백엔드 BudgetForecast.Status 와 1:1 — 알림 임계(0.80 / 1.00)를 반영.
export type BudgetForecastStatus = 'ON_TRACK' | 'AT_RISK' | 'OVER_BUDGET'

// 백엔드 BudgetForecastResponse 와 매칭. 날짜는 ISO 문자열, 금액/비율은 number.
export interface BudgetForecast {
  budgetId: number
  scope: BudgetScope
  projectTag: string | null
  period: BudgetPeriod
  limitAmount: number
  currency: string
  accumulatedCost: number
  periodStart: string
  periodEnd: string
  elapsedFraction: number
  projectedTotal: number
  projectedRatio: number | null
  projectedExceedDate: string | null
  status: BudgetForecastStatus
}

// ── 알림 ──────────────────────────────────────────────────────────
export type AlertLevel = 'WARN' | 'CRITICAL'

export interface Alert {
  id: number
  budgetId: number
  periodStart: string
  level: AlertLevel
  firedAt: string
}

// ── 인증 ──────────────────────────────────────────────────────────
export type UserRole = 'ADMIN' | 'VIEWER'

export interface LoginRequest {
  email: string
  password: string
}

// 백엔드 LoginResponse 는 token / role 만 반환한다.
export interface LoginResponse {
  token: string
  role: UserRole
}

// ── 모델 단가 ─────────────────────────────────────────────────────
// 단가 단위: 1,000 토큰당 USD (백엔드 input_price_per_1k / output_price_per_1k)
export interface ModelPrice {
  id: number
  provider: string
  model: string
  inputPricePer1k: number
  outputPricePer1k: number
  currency: string
  effectiveFrom: string
  createdAt: string
}

export interface ModelPriceCreateRequest {
  provider: string
  model: string
  inputPricePer1k: number
  outputPricePer1k: number
  currency?: string
  effectiveFrom: string // ISO-8601
}

// POST /model-prices/sync 결과 요약 (LiteLLM 자동 동기화)
export interface ModelPriceSyncResult {
  scanned: number
  inserted: number
  unchanged: number
  skipped: number
  syncedAt: string
}

// ── 비용 이상치(anomaly) ──────────────────────────────────────────
// 백엔드 CostAnomaly.scope 와 1:1. 예산/예측이 놓치는 서브시리즈 급등을
// trailing-window z-score 로 탐지한 결과를 노출한다(설명 가능한 통계, ML 아님).
export type AnomalyScope = 'GLOBAL' | 'PROJECT' | 'MODEL'

// 백엔드 CostAnomalyResponse 와 매칭. 날짜/시각은 ISO 문자열, 금액/z 는 number.
export interface CostAnomaly {
  usageDate: string // YYYY-MM-DD (UTC 일자)
  scope: AnomalyScope
  scopeKey: string | null // project_tag 또는 model; GLOBAL 이면 null
  observed: number // 그 날 관측 비용
  baseline: number // trailing-window 평균
  zScore: number
  detectedAt: string // ISO-8601
}
