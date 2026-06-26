// 일별 × 모델 비용 구성 스택 차트 — Recharts (groupBy=day,model)
import { useMemo } from 'react'
import {
  ResponsiveContainer,
  BarChart,
  Bar,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
  Legend,
} from 'recharts'
import type { UsageAggregateRow } from '../api/types'
import { formatBucketLabel, type Granularity } from '../lib/granularity'
import { EmptyState } from './EmptyState'
import { SkeletonChart } from './Skeleton'

const HEADING = '기간 × 모델 비용 구성'

// ModelDonutChart 와 동일한 oklch 팔레트로 모델 색을 일관 유지
const PALETTE = [
  'oklch(58% 0.22 265)',
  'oklch(58% 0.18 145)',
  'oklch(72% 0.19 75)',
  'oklch(58% 0.22 25)',
  'oklch(62% 0.2 320)',
  'oklch(65% 0.18 200)',
  'oklch(60% 0.2 40)',
]

interface DailyModelStackedChartProps {
  rows: UsageAggregateRow[]
  loading: boolean
  error: boolean
  granularity?: Granularity
}

interface PivotRow {
  day: string
  __date: string // 정렬 키 (Recharts dataKey 로는 쓰지 않음)
  [model: string]: string | number
}

/**
 * {bucket},model 평면 행을 스택 차트용 와이드 행으로 피벗한다.
 * - 버킷별로 모델 비용을 펼치고, 버킷 시작일 오름차순 정렬
 * - 모델은 전체 비용 합계 내림차순으로 정렬(색·범례 안정화)
 */
function pivot(
  rows: UsageAggregateRow[],
  granularity: Granularity,
): { data: PivotRow[]; models: string[] } {
  const modelTotals = new Map<string, number>()
  const byDay = new Map<string, PivotRow>()

  for (const r of rows) {
    const date = r.date ?? r.key
    const model = r.model ?? '(unknown)'
    const cost = Number(r.totalCost ?? 0)

    modelTotals.set(model, (modelTotals.get(model) ?? 0) + cost)

    let bucket = byDay.get(date)
    if (!bucket) {
      bucket = { day: formatBucketLabel(date, granularity), __date: date } as PivotRow
      byDay.set(date, bucket)
    }
    bucket[model] = Number(bucket[model] ?? 0) + cost
  }

  const models = [...modelTotals.entries()]
    .filter(([, total]) => total > 0)
    .sort((a, b) => b[1] - a[1])
    .map(([model]) => model)

  const data = [...byDay.values()].sort((a, b) =>
    String(a.__date).localeCompare(String(b.__date)),
  )

  return { data, models }
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function StackTooltip({ active, payload, label }: any) {
  if (!active || !payload?.length) return null
  const total = payload.reduce(
    (sum: number, p: { value?: number }) => sum + Number(p.value ?? 0),
    0,
  )
  return (
    <div
      className="rounded-lg px-3 py-2 text-xs shadow-lg"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: '1px solid var(--color-border)',
        minWidth: 140,
      }}
    >
      <p className="font-semibold mb-1.5" style={{ color: 'var(--color-text-primary)' }}>
        {label}
      </p>
      {payload
        .filter((p: { value?: number }) => Number(p.value ?? 0) > 0)
        .map((p: { name: string; value: number; color: string }) => (
          <div key={p.name} className="flex items-center justify-between gap-3">
            <span className="flex items-center gap-1.5" style={{ color: 'var(--color-text-secondary)' }}>
              <span
                className="inline-block rounded-full"
                style={{ width: 8, height: 8, backgroundColor: p.color }}
              />
              {p.name}
            </span>
            <span style={{ color: 'var(--color-text-primary)' }}>
              ${Number(p.value).toFixed(4)}
            </span>
          </div>
        ))}
      <div
        className="flex items-center justify-between gap-3 mt-1.5 pt-1.5 font-semibold"
        style={{ borderTop: '1px solid var(--color-border)', color: 'var(--color-text-primary)' }}
      >
        <span>합계</span>
        <span>${total.toFixed(4)}</span>
      </div>
    </div>
  )
}

export function DailyModelStackedChart({
  rows,
  loading,
  error,
  granularity = 'day',
}: DailyModelStackedChartProps) {
  // 훅 규칙: 조건부 early return 이전에 호출되어야 한다
  const { data, models } = useMemo(() => pivot(rows, granularity), [rows, granularity])

  if (loading) return <SkeletonChart />
  if (error) {
    return (
      <section
        className="rounded-xl p-6"
        style={{ backgroundColor: 'var(--color-surface-raised)', border: '1px solid var(--color-border)', boxShadow: 'var(--shadow-card)' }}
      >
        <h2 className="text-sm font-semibold mb-4" style={{ color: 'var(--color-text-primary)' }}>{HEADING}</h2>
        <EmptyState title="데이터 없음" description="데이터를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요." />
      </section>
    )
  }

  return (
    <section
      className="rounded-xl p-6"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: '1px solid var(--color-border)',
        boxShadow: 'var(--shadow-card)',
      }}
      aria-label="기간 × 모델 비용 구성 스택 차트"
    >
      <div className="flex items-baseline justify-between mb-5">
        <h2 className="text-sm font-semibold" style={{ color: 'var(--color-text-primary)' }}>
          {HEADING}
        </h2>
        <span className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
          해당 기간에 어떤 모델에 얼마를 썼는지
        </span>
      </div>

      {data.length === 0 || models.length === 0 ? (
        <EmptyState title="데이터 없음" description="선택한 기간에 모델 비용 데이터가 없습니다." />
      ) : (
        <ResponsiveContainer width="100%" height={260}>
          <BarChart data={data} margin={{ top: 4, right: 8, left: 0, bottom: 0 }}>
            <CartesianGrid strokeDasharray="3 3" stroke="oklch(88% 0.008 260)" vertical={false} />
            <XAxis
              dataKey="day"
              tick={{ fontSize: 11, fill: 'oklch(45% 0.01 260)' }}
              axisLine={false}
              tickLine={false}
            />
            <YAxis
              tickFormatter={(v: number) => `$${v.toFixed(2)}`}
              tick={{ fontSize: 11, fill: 'oklch(45% 0.01 260)' }}
              axisLine={false}
              tickLine={false}
              width={56}
            />
            <Tooltip content={<StackTooltip />} cursor={{ fill: 'oklch(95% 0.01 260)', opacity: 0.5 }} />
            <Legend
              iconType="circle"
              iconSize={8}
              formatter={(value: string) => (
                <span style={{ fontSize: 11, color: 'oklch(45% 0.01 260)' }}>{value}</span>
              )}
            />
            {models.map((model, i) => (
              <Bar
                key={model}
                dataKey={model}
                stackId="cost"
                fill={PALETTE[i % PALETTE.length]}
                radius={i === models.length - 1 ? [3, 3, 0, 0] : [0, 0, 0, 0]}
                maxBarSize={48}
              />
            ))}
          </BarChart>
        </ResponsiveContainer>
      )}
    </section>
  )
}
