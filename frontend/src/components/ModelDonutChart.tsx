// 모델별 비용 도넛차트 — Recharts
import {
  ResponsiveContainer,
  PieChart,
  Pie,
  Cell,
  Tooltip,
  Legend,
} from 'recharts'
import type { UsageAggregateRow } from '../api/types'
import { EmptyState } from './EmptyState'
import { SkeletonChart } from './Skeleton'

// 디자인 팔레트와 어울리는 oklch 색상 시리즈
const PALETTE = [
  'oklch(58% 0.22 265)', // accent blue
  'oklch(58% 0.18 145)', // success green
  'oklch(72% 0.19 75)',  // warning amber
  'oklch(58% 0.22 25)',  // danger rose
  'oklch(62% 0.2 320)',  // purple
  'oklch(65% 0.18 200)', // teal
  'oklch(60% 0.2 40)',   // orange
]

interface ModelDonutChartProps {
  rows: UsageAggregateRow[]
  loading: boolean
  error: boolean
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function CustomTooltip({ active, payload }: any) {
  if (!active || !payload?.length) return null
  const entry = payload[0]
  return (
    <div
      className="rounded-lg px-3 py-2 text-xs shadow-lg"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: '1px solid var(--color-border)',
      }}
    >
      <p className="font-semibold mb-1" style={{ color: 'var(--color-text-primary)' }}>
        {entry.name}
      </p>
      <p style={{ color: entry.payload.fill }}>
        ${Number(entry.value).toFixed(4)}
      </p>
    </div>
  )
}

export function ModelDonutChart({ rows, loading, error }: ModelDonutChartProps) {
  if (loading) return <SkeletonChart />
  if (error) {
    return (
      <div
        className="rounded-xl p-6"
        style={{ backgroundColor: 'var(--color-surface-raised)', border: '1px solid var(--color-border)', boxShadow: 'var(--shadow-card)' }}
      >
        <h2 className="text-sm font-semibold mb-4" style={{ color: 'var(--color-text-primary)' }}>모델별 비용</h2>
        <EmptyState title="데이터 없음" description="데이터를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요." />
      </div>
    )
  }

  const data = rows
    .filter((r) => (r.totalCost ?? 0) > 0)
    .map((r) => ({
      name: r.key,
      value: Number(r.totalCost ?? 0),
    }))

  return (
    <section
      className="rounded-xl p-6"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: '1px solid var(--color-border)',
        boxShadow: 'var(--shadow-card)',
      }}
      aria-label="모델별 비용 도넛 차트"
    >
      <h2 className="text-sm font-semibold mb-5" style={{ color: 'var(--color-text-primary)' }}>
        모델별 비용
      </h2>

      {data.length === 0 ? (
        <EmptyState title="데이터 없음" description="선택한 기간에 모델 비용 데이터가 없습니다." />
      ) : (
        <ResponsiveContainer width="100%" height={220}>
          <PieChart>
            <Pie
              data={data}
              dataKey="value"
              nameKey="name"
              cx="50%"
              cy="50%"
              innerRadius={55}
              outerRadius={80}
              paddingAngle={3}
              strokeWidth={0}
            >
              {data.map((_, i) => (
                <Cell key={i} fill={PALETTE[i % PALETTE.length]} />
              ))}
            </Pie>
            <Tooltip content={<CustomTooltip />} />
            <Legend
              iconType="circle"
              iconSize={8}
              formatter={(value: string) => (
                <span style={{ fontSize: 11, color: 'oklch(45% 0.01 260)' }}>{value}</span>
              )}
            />
          </PieChart>
        </ResponsiveContainer>
      )}
    </section>
  )
}
