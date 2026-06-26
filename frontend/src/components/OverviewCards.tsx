// 개요 카드 — 이번 달 총비용, 예산 소진율 게이지, 미가격 건수
import type { UsageAggregateRow, Budget } from '../api/types'
import { Skeleton } from './Skeleton'

interface OverviewCardsProps {
  rows: UsageAggregateRow[]
  budgets: Budget[]
  unpricedCount: number
  loading: boolean
}

function formatUSD(amount: number): string {
  return new Intl.NumberFormat('en-US', {
    style: 'currency',
    currency: 'USD',
    minimumFractionDigits: 2,
    maximumFractionDigits: 4,
  }).format(amount)
}

interface StatCardProps {
  label: string
  value: React.ReactNode
  sub?: React.ReactNode
  accent?: boolean
}

function StatCard({ label, value, sub, accent }: StatCardProps) {
  return (
    <div
      className="rounded-xl px-6 py-5 flex flex-col gap-1"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: `1px solid ${accent ? 'var(--color-accent)' : 'var(--color-border)'}`,
        boxShadow: 'var(--shadow-card)',
      }}
    >
      <span className="text-xs font-medium tracking-wide uppercase" style={{ color: 'var(--color-text-secondary)' }}>
        {label}
      </span>
      <span className="text-2xl font-bold tracking-tight" style={{ color: 'var(--color-text-primary)' }}>
        {value}
      </span>
      {sub && (
        <span className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
          {sub}
        </span>
      )}
    </div>
  )
}

interface BurnGaugeProps {
  accumulated: number
  limit: number
  label: string
}

function BurnGauge({ accumulated, limit, label }: BurnGaugeProps) {
  const pct = limit > 0 ? Math.min((accumulated / limit) * 100, 100) : 0
  const isCritical = pct >= 100
  const isWarn = pct >= 80 && !isCritical
  const barColor = isCritical
    ? 'var(--color-danger)'
    : isWarn
    ? 'var(--color-warning)'
    : 'var(--color-accent)'

  return (
    <div
      className="rounded-xl px-6 py-5 flex flex-col gap-3"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: `1px solid ${isCritical ? 'var(--color-danger)' : 'var(--color-border)'}`,
        boxShadow: 'var(--shadow-card)',
      }}
    >
      <div className="flex items-center justify-between">
        <span className="text-xs font-medium tracking-wide uppercase" style={{ color: 'var(--color-text-secondary)' }}>
          예산 소진율
        </span>
        <span
          className="text-xs font-semibold px-2 py-0.5 rounded-full"
          style={{
            backgroundColor: isCritical
              ? 'oklch(95% 0.04 25)'
              : isWarn
              ? 'oklch(96% 0.04 75)'
              : 'var(--color-accent-subtle)',
            color: barColor,
          }}
        >
          {pct.toFixed(1)}%
        </span>
      </div>
      <div
        className="h-2 rounded-full overflow-hidden"
        style={{ backgroundColor: 'var(--color-border)' }}
        role="progressbar"
        aria-valuenow={pct}
        aria-valuemin={0}
        aria-valuemax={100}
        aria-label={`예산 소진율 ${pct.toFixed(1)}%`}
      >
        <div
          className="h-full rounded-full transition-all duration-500"
          style={{ width: `${pct}%`, backgroundColor: barColor }}
        />
      </div>
      <div className="flex justify-between text-xs" style={{ color: 'var(--color-text-secondary)' }}>
        <span>{formatUSD(accumulated)}</span>
        <span>한도 {formatUSD(limit)}</span>
      </div>
      <span className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
        {label}
      </span>
    </div>
  )
}

export function OverviewCards({ rows, budgets, unpricedCount, loading }: OverviewCardsProps) {
  if (loading) {
    return (
      <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
        {[0, 1, 2].map((i) => (
          <div
            key={i}
            className="rounded-xl px-6 py-5 space-y-3"
            style={{ backgroundColor: 'var(--color-surface-raised)', border: '1px solid var(--color-border)' }}
          >
            <Skeleton className="h-3 w-1/3" />
            <Skeleton className="h-7 w-1/2" />
          </div>
        ))}
      </div>
    )
  }

  const totalCost = rows.reduce((sum, r) => sum + (r.totalCost ?? 0), 0)
  const totalEvents = rows.reduce((sum, r) => sum + r.eventCount, 0)

  // 첫 번째 활성 예산 사용
  const activeBudget = budgets.find((b) => b.active)

  return (
    <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
      <StatCard
        label="기간 총비용"
        value={formatUSD(totalCost)}
        sub={`이벤트 ${totalEvents.toLocaleString()}건`}
        accent
      />
      {activeBudget ? (
        <BurnGauge
          accumulated={activeBudget.accumulatedCost}
          limit={activeBudget.limitAmount}
          label={activeBudget.scope === 'GLOBAL' ? '전체 예산' : `프로젝트: ${activeBudget.projectTag ?? '-'}`}
        />
      ) : (
        <StatCard
          label="예산"
          value="미설정"
          sub="예산 탭에서 설정하세요"
        />
      )}
      <StatCard
        label="미가격 이벤트"
        value={unpricedCount.toLocaleString()}
        sub={unpricedCount > 0 ? '가격 미등록 모델 포함' : '모든 이벤트에 가격 적용됨'}
      />
    </div>
  )
}
