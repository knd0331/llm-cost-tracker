// 일별 비용 라인차트 — Recharts
import {
  ResponsiveContainer,
  LineChart,
  Line,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
  ReferenceLine,
} from 'recharts'
import type { UsageAggregateRow } from '../api/types'
import { formatBucketLabel, type Granularity } from '../lib/granularity'
import { EmptyState } from './EmptyState'
import { SkeletonChart } from './Skeleton'

const HEADING = '기간별 비용 추이'

interface DailyCostChartProps {
  rows: UsageAggregateRow[]
  loading: boolean
  error: boolean
  granularity?: Granularity
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function CustomTooltip({ active, payload, label }: any) {
  if (!active || !payload?.length) return null
  return (
    <div
      className="rounded-lg px-3 py-2 text-xs shadow-lg"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: '1px solid var(--color-border)',
      }}
    >
      <p className="font-semibold mb-1" style={{ color: 'var(--color-text-primary)' }}>{label}</p>
      <p style={{ color: 'var(--color-accent)' }}>
        ${Number(payload[0]?.value ?? 0).toFixed(4)}
      </p>
    </div>
  )
}

export function DailyCostChart({ rows, loading, error, granularity = 'day' }: DailyCostChartProps) {
  if (loading) return <SkeletonChart />
  if (error) {
    return (
      <div
        className="rounded-xl p-6"
        style={{ backgroundColor: 'var(--color-surface-raised)', border: '1px solid var(--color-border)', boxShadow: 'var(--shadow-card)' }}
      >
        <h2 className="text-sm font-semibold mb-4" style={{ color: 'var(--color-text-primary)' }}>{HEADING}</h2>
        <EmptyState title="데이터 없음" description="데이터를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요." />
      </div>
    )
  }

  const data = rows.map((r) => ({
    day: formatBucketLabel(r.date ?? r.key, granularity),
    cost: Number(r.totalCost ?? 0),
  }))

  return (
    <section
      className="rounded-xl p-6"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: '1px solid var(--color-border)',
        boxShadow: 'var(--shadow-card)',
      }}
      aria-label="기간별 비용 추이 차트"
    >
      <h2 className="text-sm font-semibold mb-5" style={{ color: 'var(--color-text-primary)' }}>
        {HEADING}
      </h2>

      {data.length === 0 ? (
        <EmptyState title="데이터 없음" description="선택한 기간에 사용량이 없습니다." />
      ) : (
        <ResponsiveContainer width="100%" height={200}>
          <LineChart data={data} margin={{ top: 4, right: 8, left: 0, bottom: 0 }}>
            <CartesianGrid
              strokeDasharray="3 3"
              stroke="oklch(88% 0.008 260)"
              vertical={false}
            />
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
            <Tooltip content={<CustomTooltip />} />
            <ReferenceLine y={0} stroke="oklch(88% 0.008 260)" />
            <Line
              type="monotone"
              dataKey="cost"
              stroke="oklch(58% 0.22 265)"
              strokeWidth={2}
              dot={{ r: 3, fill: 'oklch(58% 0.22 265)', strokeWidth: 0 }}
              activeDot={{ r: 5, fill: 'oklch(58% 0.22 265)', strokeWidth: 2, stroke: 'white' }}
            />
          </LineChart>
        </ResponsiveContainer>
      )}
    </section>
  )
}
