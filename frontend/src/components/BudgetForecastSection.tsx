// 예산 소진율 예측 섹션 — 사전 경고 카드 + GLOBAL 누적/투영 차트
// 기존 알림은 80%/100% 초과 "후" 발화하지만, 이 섹션은 현재 페이스를 기간 끝까지
// 선형 투영하여 한도 초과 "전"에 미리 경고한다.
import { useMemo } from 'react'
import {
  ResponsiveContainer,
  ComposedChart,
  Area,
  Line,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
  Legend,
  ReferenceLine,
} from 'recharts'
import type { BudgetForecast, BudgetForecastStatus, UsageAggregateRow } from '../api/types'
import { useBudgetForecast } from '../hooks/useBudgets'
import { useDailyCost } from '../hooks/useUsage'
import { budgetPeriodLabel } from '../lib/budget'
import { EmptyState, ErrorState } from './EmptyState'
import { SkeletonCard } from './Skeleton'

function formatUSD(amount: number): string {
  return new Intl.NumberFormat('en-US', {
    style: 'currency',
    currency: 'USD',
    minimumFractionDigits: 2,
  }).format(amount)
}

// 상태별 색·라벨 (oklch — 알림 임계 0.80/1.00 반영)
interface StatusStyle {
  label: string
  color: string // 텍스트/막대 강조색
  bg: string // 배지 배경
}

const STATUS_STYLES: Record<BudgetForecastStatus, StatusStyle> = {
  ON_TRACK: { label: '정상', color: 'oklch(58% 0.18 145)', bg: 'oklch(95% 0.05 145)' },
  AT_RISK: { label: '위험', color: 'oklch(62% 0.17 75)', bg: 'oklch(95% 0.06 75)' },
  OVER_BUDGET: { label: '초과 예상', color: 'oklch(58% 0.22 25)', bg: 'oklch(95% 0.05 25)' },
}

function scopeLabel(f: BudgetForecast): string {
  return f.scope === 'GLOBAL' ? '전체' : (f.projectTag ?? 'PROJECT')
}

// ── 예측 카드 (MUST) ─────────────────────────────────────────────
function ForecastCard({ forecast }: { forecast: BudgetForecast }) {
  const s = STATUS_STYLES[forecast.status]
  const ratio = forecast.projectedRatio // null = 한도 없음

  // 투영 막대: 100% 한도선을 시각적으로 넘기게 그린다.
  // 막대 트랙 폭의 100% = 한도(2/3 지점), 막대는 투영 비율에 비례하되 최대 150%까지.
  const LIMIT_MARK = 66.67 // 트랙 내 한도(100%) 위치 (%)
  const ratioPct = ratio != null ? ratio * 100 : 0
  const barWidthPct =
    ratio != null ? Math.min((ratioPct / 100) * LIMIT_MARK, 100) : 0
  const overLimit = ratio != null && ratio >= 1.0

  return (
    <article
      className="rounded-xl px-5 py-4 flex flex-col gap-3"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: `1px solid ${overLimit ? s.color : 'var(--color-border)'}`,
        boxShadow: 'var(--shadow-card)',
      }}
    >
      {/* 헤더: 범위·주기 라벨 + 상태 배지 */}
      <div className="flex items-start justify-between gap-2">
        <div className="flex items-center gap-1.5 flex-wrap">
          <span
            className="text-xs font-medium px-2 py-0.5 rounded-full"
            style={{ backgroundColor: 'var(--color-accent-subtle)', color: 'var(--color-accent)' }}
          >
            {scopeLabel(forecast)}
          </span>
          <span
            className="text-xs font-medium px-2 py-0.5 rounded-full"
            style={{ border: '1px solid var(--color-border)', color: 'var(--color-text-secondary)' }}
            aria-label={`예산 주기 ${budgetPeriodLabel(forecast.period)}`}
          >
            {budgetPeriodLabel(forecast.period)}
          </span>
        </div>
        <span
          className="text-xs font-semibold px-2 py-0.5 rounded-full"
          style={{ backgroundColor: s.bg, color: s.color }}
        >
          {s.label}
        </span>
      </div>

      {/* 누적 vs 한도 + 투영 */}
      <div className="flex items-baseline justify-between text-sm tabular-nums">
        <span style={{ color: 'var(--color-text-secondary)' }}>
          현재 {formatUSD(forecast.accumulatedCost)}
          <span className="mx-1">/</span>
          한도 {formatUSD(forecast.limitAmount)}
        </span>
        <span className="font-semibold" style={{ color: s.color }}>
          예상 {formatUSD(forecast.projectedTotal)}
          {ratio != null && (
            <span className="text-xs font-normal ml-1">({(ratio * 100).toFixed(0)}%)</span>
          )}
        </span>
      </div>

      {/* 투영 막대 — 100% 한도선을 넘겨 그린다 */}
      <div>
        <div
          className="relative h-2 rounded-full overflow-visible"
          style={{ backgroundColor: 'var(--color-border)' }}
          role="progressbar"
          aria-valuenow={Math.round(ratioPct)}
          aria-valuemin={0}
          aria-valuemax={150}
          aria-label="투영 소진율"
        >
          {/* 투영 막대 */}
          <div
            className="h-full rounded-full transition-all duration-500"
            style={{ width: `${barWidthPct}%`, backgroundColor: s.color }}
          />
          {/* 100% 한도선 (점선 마커) */}
          <div
            className="absolute top-[-2px] bottom-[-2px]"
            style={{
              left: `${LIMIT_MARK}%`,
              width: 2,
              backgroundColor: 'var(--color-text-secondary)',
              opacity: 0.7,
            }}
            aria-hidden
          />
        </div>
        <div className="flex justify-between text-[10px] mt-1" style={{ color: 'var(--color-text-secondary)' }}>
          <span>0</span>
          <span style={{ marginRight: `${100 - LIMIT_MARK}%` }}>한도(100%)</span>
        </div>
      </div>

      {/* 예상 초과일 */}
      {forecast.projectedExceedDate && (
        <p className="text-xs tabular-nums" style={{ color: s.color }}>
          예상 초과일: <span className="font-semibold">{forecast.projectedExceedDate}</span>
        </p>
      )}
    </article>
  )
}

// ── GLOBAL 누적/투영 차트 (SHOULD) ────────────────────────────────
interface ChartRow {
  day: string
  actualCumulative: number | null
  projected: number | null
}

function formatDay(str: string): string {
  const parts = str.split('-')
  if (parts.length === 3) return `${parts[1]}/${parts[2]}`
  return str
}

/**
 * GLOBAL 예측 + 일별 비용 행으로 차트 데이터를 만든다.
 * - 실제 누적: useDailyCost 의 일별 totalCost 를 날짜순 running-sum
 * - 투영 라인: 마지막 실제 누적점에서 시작해 기간 종료 시점 projectedTotal 까지 직선
 *   (dashed Line, connectNulls 로 점 2개만 잇는다)
 */
function buildChartData(
  dailyRows: UsageAggregateRow[],
  global: BudgetForecast,
): ChartRow[] {
  // 날짜 오름차순 정렬 후 running-sum
  const sorted = [...dailyRows]
    .filter((r) => (r.date ?? r.key) != null)
    .sort((a, b) => String(a.date ?? a.key).localeCompare(String(b.date ?? b.key)))

  let cumulative = 0
  const rows: ChartRow[] = sorted.map((r) => {
    cumulative += Number(r.totalCost ?? 0)
    const date = String(r.date ?? r.key)
    return { day: formatDay(date), actualCumulative: cumulative, projected: null }
  })

  if (rows.length === 0) return rows

  // 투영 라인의 시작점 = 마지막 실제 누적점
  const last = rows[rows.length - 1]
  last.projected = last.actualCumulative

  // 투영 종료점 = 기간 종료(periodEnd) 에 projectedTotal
  const endDay = formatDay(global.periodEnd.slice(0, 10))
  rows.push({ day: endDay, actualCumulative: null, projected: global.projectedTotal })

  return rows
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function ForecastTooltip({ active, payload, label }: any) {
  if (!active || !payload?.length) return null
  return (
    <div
      className="rounded-lg px-3 py-2 text-xs shadow-lg"
      style={{ backgroundColor: 'var(--color-surface-raised)', border: '1px solid var(--color-border)', minWidth: 140 }}
    >
      <p className="font-semibold mb-1.5" style={{ color: 'var(--color-text-primary)' }}>{label}</p>
      {payload
        .filter((p: { value?: number | null }) => p.value != null)
        .map((p: { name: string; value: number; color: string }) => (
          <div key={p.name} className="flex items-center justify-between gap-3">
            <span className="flex items-center gap-1.5" style={{ color: 'var(--color-text-secondary)' }}>
              <span className="inline-block rounded-full" style={{ width: 8, height: 8, backgroundColor: p.color }} />
              {p.name}
            </span>
            <span className="tabular-nums" style={{ color: 'var(--color-text-primary)' }}>
              ${Number(p.value).toFixed(2)}
            </span>
          </div>
        ))}
    </div>
  )
}

function GlobalForecastChart({ global }: { global: BudgetForecast }) {
  // 예산 주기와 무관하게 실제 period_start~period_end 윈도로 일별 비용을 가져온다.
  // tz=UTC 로 백엔드 period_start 경계와 맞춘다. (이전엔 월 1일로 고정돼 일/주/연에서 윈도가 틀어졌음)
  const periodFrom = useMemo(() => global.periodStart.slice(0, 10), [global.periodStart])
  const { data: dailyRows } = useDailyCost({
    from: periodFrom,
    to: global.periodEnd.slice(0, 10),
    tz: 'UTC',
  })

  const chartData = useMemo(
    () => buildChartData(dailyRows ?? [], global),
    [dailyRows, global],
  )

  if (chartData.length === 0) {
    return (
      <EmptyState title="데이터 없음" description="이번 기간 일별 비용 데이터가 아직 없습니다." />
    )
  }

  const actualColor = 'oklch(58% 0.22 265)'
  const projectedColor = STATUS_STYLES[global.status].color

  return (
    <ResponsiveContainer width="100%" height={260}>
      <ComposedChart data={chartData} margin={{ top: 8, right: 12, left: 0, bottom: 0 }}>
        <CartesianGrid strokeDasharray="3 3" stroke="oklch(88% 0.008 260)" vertical={false} />
        <XAxis
          dataKey="day"
          tick={{ fontSize: 11, fill: 'oklch(45% 0.01 260)' }}
          axisLine={false}
          tickLine={false}
        />
        <YAxis
          tickFormatter={(v: number) => `$${v.toFixed(0)}`}
          tick={{ fontSize: 11, fill: 'oklch(45% 0.01 260)' }}
          axisLine={false}
          tickLine={false}
          width={56}
        />
        <Tooltip content={<ForecastTooltip />} cursor={{ stroke: 'oklch(80% 0.01 260)' }} />
        <Legend
          iconType="line"
          formatter={(value: string) => (
            <span style={{ fontSize: 11, color: 'oklch(45% 0.01 260)' }}>{value}</span>
          )}
        />
        <Area
          type="monotone"
          dataKey="actualCumulative"
          name="실제 누적"
          stroke={actualColor}
          fill={actualColor}
          fillOpacity={0.18}
          strokeWidth={2}
          connectNulls
          isAnimationActive={false}
        />
        <Line
          type="monotone"
          dataKey="projected"
          name="투영"
          stroke={projectedColor}
          strokeWidth={2}
          strokeDasharray="5 5"
          dot={{ r: 3 }}
          connectNulls
          isAnimationActive={false}
        />
        <ReferenceLine
          y={global.limitAmount}
          stroke="var(--color-danger)"
          strokeDasharray="4 4"
          label={{
            value: `한도 ${formatUSD(global.limitAmount)}`,
            position: 'insideTopRight',
            fontSize: 11,
            fill: 'var(--color-danger)',
          }}
        />
      </ComposedChart>
    </ResponsiveContainer>
  )
}

// ── 섹션 컨테이너 ─────────────────────────────────────────────────
export function BudgetForecastSection() {
  const { data: forecasts, isLoading, error } = useBudgetForecast()

  const list = forecasts ?? []
  // 여러 전체(GLOBAL) 예산(주기별) 중 누적/투영 차트는 월 단위를 우선 표시하고, 없으면 첫 번째.
  const global = useMemo(() => {
    const globals = list.filter((f) => f.scope === 'GLOBAL')
    return globals.find((f) => f.period === 'MONTHLY') ?? globals[0] ?? null
  }, [list])

  return (
    <section
      className="rounded-xl p-6"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: '1px solid var(--color-border)',
        boxShadow: 'var(--shadow-card)',
      }}
      aria-label="예산 소진율 예측"
    >
      <div className="flex items-baseline justify-between mb-5">
        <h2 className="text-sm font-semibold" style={{ color: 'var(--color-text-primary)' }}>
          예산 소진율 예측
        </h2>
        <span className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
          현재 페이스로 각 예산의 기간(일·주·월·연) 끝까지 가면 얼마를 쓸지
        </span>
      </div>

      {isLoading ? (
        <div className="grid gap-3 sm:grid-cols-2">
          <SkeletonCard />
          <SkeletonCard />
        </div>
      ) : error ? (
        <ErrorState message="예측을 불러오지 못했습니다." />
      ) : list.length === 0 ? (
        <EmptyState title="예측 없음" description="활성 예산이 없습니다. 예산을 설정하면 예측이 표시됩니다." />
      ) : (
        <div className="flex flex-col gap-6">
          {/* GLOBAL 누적/투영 차트 — 어느 주기 예산 기준인지 명시 */}
          {global && (
            <div className="flex flex-col gap-2">
              <p className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
                누적·투영 차트 ·{' '}
                <span className="font-medium" style={{ color: 'var(--color-text-primary)' }}>
                  전체 · {budgetPeriodLabel(global.period)}
                </span>{' '}
                예산 기준
              </p>
              <GlobalForecastChart global={global} />
            </div>
          )}

          {/* 예산별 예측 카드 */}
          <div className="grid gap-3 sm:grid-cols-2">
            {list.map((f) => (
              <ForecastCard key={f.budgetId} forecast={f} />
            ))}
          </div>
        </div>
      )}
    </section>
  )
}
