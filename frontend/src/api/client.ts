// API fetch 클라이언트 — /api/* 를 백엔드로 라우팅 (dev: vite proxy, prod: nginx)
import type {
  UsageQueryParams,
  UsageResponse,
  Budget,
  BudgetCreateRequest,
  BudgetPatchRequest,
  BudgetForecast,
  Alert,
  LoginRequest,
  LoginResponse,
  UserRole,
  ModelPrice,
  ModelPriceCreateRequest,
  ModelPriceSyncResult,
  CostAnomaly,
} from './types'

// ── 인증 토큰·역할 저장 (localStorage) ────────────────────────────
const TOKEN_KEY = 'tl_token'
const ROLE_KEY = 'tl_role'

export function getToken(): string | null {
  return localStorage.getItem(TOKEN_KEY)
}

export function getRole(): UserRole | null {
  return localStorage.getItem(ROLE_KEY) as UserRole | null
}

export function setAuth(token: string, role: UserRole): void {
  localStorage.setItem(TOKEN_KEY, token)
  localStorage.setItem(ROLE_KEY, role)
}

export function clearAuth(): void {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(ROLE_KEY)
}

/** 401 발생 시 앱 전역에 재인증 필요를 알리는 이벤트 (AuthProvider 가 구독) */
export const UNAUTHORIZED_EVENT = 'tl:unauthorized'

// ── 기본 fetch 래퍼 ───────────────────────────────────────────────
async function apiFetch<T>(path: string, init: RequestInit = {}): Promise<T> {
  const token = getToken()
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    ...(init.headers as Record<string, string> | undefined),
  }
  if (token) {
    headers['Authorization'] = `Bearer ${token}`
  }

  const res = await fetch(`/api${path}`, { ...init, headers })

  // 토큰 만료/무효 → 인증 정보 폐기 후 로그인 화면 복귀 신호
  if (res.status === 401) {
    clearAuth()
    window.dispatchEvent(new CustomEvent(UNAUTHORIZED_EVENT))
    throw new Error('인증이 만료되었습니다. 다시 로그인해 주세요.')
  }

  if (!res.ok) {
    let message = `HTTP ${res.status}`
    try {
      const body = await res.json()
      message = body?.message ?? body?.error ?? message
    } catch {
      // JSON 파싱 실패 — 기본 메시지 사용
    }
    throw new Error(message)
  }

  // 204 No Content
  if (res.status === 204) return undefined as unknown as T

  return res.json() as Promise<T>
}

function buildQuery(params: Record<string, string | undefined>): string {
  const q = new URLSearchParams()
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== '') q.set(k, v)
  }
  const s = q.toString()
  return s ? `?${s}` : ''
}

// ── 날짜(YYYY-MM-DD) → ISO OffsetDateTime 변환 ────────────────────
// 백엔드 GET /usage 의 from/to 는 @DateTimeFormat(ISO.DATE_TIME) OffsetDateTime 이라
// 날짜만 보내면 400 이 난다. 한국 시간대(고정 +09:00, DST 없음) 하루 경계로 변환한다.
const KST_OFFSET = '+09:00'
const DATE_ONLY = /^\d{4}-\d{2}-\d{2}$/

function toIsoRangeStart(date: string): string {
  return DATE_ONLY.test(date) ? `${date}T00:00:00${KST_OFFSET}` : date
}

function toIsoRangeEnd(date: string): string {
  return DATE_ONLY.test(date) ? `${date}T23:59:59.999${KST_OFFSET}` : date
}

// ── 인증 ──────────────────────────────────────────────────────────
export const authApi = {
  login: (body: LoginRequest) =>
    apiFetch<LoginResponse>('/auth/login', {
      method: 'POST',
      body: JSON.stringify(body),
    }),
}

// ── 집계 조회 ─────────────────────────────────────────────────────
export const usageApi = {
  aggregate: (params: UsageQueryParams) =>
    apiFetch<UsageResponse>(
      `/usage${buildQuery({
        from: toIsoRangeStart(params.from),
        to: toIsoRangeEnd(params.to),
        groupBy: params.groupBy,
        project: params.project,
        model: params.model,
        tz: params.tz ?? 'Asia/Seoul',
      })}`,
    ),
}

// ── 예산 ──────────────────────────────────────────────────────────
export const budgetsApi = {
  list: () => apiFetch<Budget[]>('/budgets'),

  // 활성 예산별 소진율 예측 (사전 경고용)
  forecast: () => apiFetch<BudgetForecast[]>('/budgets/forecast'),

  create: (body: BudgetCreateRequest) =>
    apiFetch<Budget>('/budgets', {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  patch: (id: number, body: BudgetPatchRequest) =>
    apiFetch<Budget>(`/budgets/${id}`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    }),

  remove: (id: number) =>
    apiFetch<void>(`/budgets/${id}`, { method: 'DELETE' }),
}

// ── 알림 ──────────────────────────────────────────────────────────
export const alertsApi = {
  list: () => apiFetch<Alert[]>('/alerts'),
}

// ── 모델 단가 ─────────────────────────────────────────────────────
export const modelPricesApi = {
  list: () => apiFetch<ModelPrice[]>('/model-prices'),

  create: (body: ModelPriceCreateRequest) =>
    apiFetch<ModelPrice>('/model-prices', {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  // LiteLLM 카탈로그에서 최신 단가 자동 동기화 (ADMIN 전용)
  sync: () =>
    apiFetch<ModelPriceSyncResult>('/model-prices/sync', { method: 'POST' }),
}

// ── 비용 이상치 ───────────────────────────────────────────────────
export const anomaliesApi = {
  // 탐지된 비용 급등 목록 (usage_date DESC / z_score DESC). 인증된 모든 사용자 조회.
  list: () => apiFetch<CostAnomaly[]>('/usage/anomalies'),
}
