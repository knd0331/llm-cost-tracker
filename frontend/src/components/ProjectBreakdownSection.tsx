// 프로젝트별 비용 + 드릴다운 (groupBy=project → 선택 시 그 프로젝트의 day,model)
import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { usageApi } from '../api/client'
import type { UsageAggregateRow } from '../api/types'
import { useCostByProject } from '../hooks/useUsage'
import { DailyModelStackedChart } from './DailyModelStackedChart'
import { EmptyState } from './EmptyState'
import { SkeletonChart } from './Skeleton'

interface ProjectBreakdownSectionProps {
  // 전역 프로젝트 필터는 의도적으로 제외 — 항상 프로젝트 간 비교가 가능하도록
  from: string
  to: string
  tz: string
}

const UNTAGGED = '(untagged)'

// 드릴다운 차원: 일별×모델 구성 / 유저별 비용
type DrillMode = 'day-model' | 'user'

const DRILL_MODES: { value: DrillMode; label: string }[] = [
  { value: 'day-model', label: '일별 모델 구성' },
  { value: 'user', label: '유저별' },
]

// api_key.user_id 가 NULL 인(미귀속) 이벤트의 라벨
const UNATTRIBUTED = '(미귀속)'

export function ProjectBreakdownSection({ from, to, tz }: ProjectBreakdownSectionProps) {
  const baseParams = { from, to, tz }
  const projectQuery = useCostByProject(baseParams)
  const [selected, setSelected] = useState<string | null>(null)
  const [drillMode, setDrillMode] = useState<DrillMode>('day-model')

  // 드릴다운: 선택된 프로젝트의 일별×모델 (untagged 는 실태그가 아니라 비활성)
  const drillQuery = useQuery({
    // 'drilldown' 세그먼트로 Dashboard 의 day-model 쿼리와 캐시 네임스페이스를 분리
    queryKey: ['usage', 'drilldown', 'day-model', { ...baseParams, project: selected }],
    queryFn: () =>
      usageApi.aggregate({ ...baseParams, groupBy: 'day,model', project: selected ?? undefined }),
    enabled: !!selected && drillMode === 'day-model',
    staleTime: 60_000,
    retry: 1,
  })

  // 드릴다운: 선택된 프로젝트의 유저별 비용 (groupBy=user, project 필터)
  const userDrillQuery = useQuery({
    queryKey: ['usage', 'drilldown', 'user', { ...baseParams, project: selected }],
    queryFn: () =>
      usageApi.aggregate({ ...baseParams, groupBy: 'user', project: selected ?? undefined }),
    enabled: !!selected && drillMode === 'user',
    staleTime: 60_000,
    retry: 1,
  })

  const rows: UsageAggregateRow[] = projectQuery.data ?? []
  const maxCost = rows.reduce((m, r) => Math.max(m, Number(r.totalCost ?? 0)), 0)
  const sorted = [...rows].sort((a, b) => Number(b.totalCost ?? 0) - Number(a.totalCost ?? 0))

  return (
    <section
      className="rounded-xl p-6"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: '1px solid var(--color-border)',
        boxShadow: 'var(--shadow-card)',
      }}
      aria-label="프로젝트별 비용"
    >
      <div className="flex items-baseline justify-between mb-5">
        <h2 className="text-sm font-semibold" style={{ color: 'var(--color-text-primary)' }}>
          프로젝트별 비용
        </h2>
        <span className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
          행을 누르면 일별 모델 구성으로 드릴다운
        </span>
      </div>

      {projectQuery.isLoading ? (
        <SkeletonChart />
      ) : projectQuery.error ? (
        <EmptyState title="데이터 없음" description="데이터를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요." />
      ) : sorted.length === 0 ? (
        <EmptyState title="데이터 없음" description="선택한 기간에 프로젝트 사용량이 없습니다." />
      ) : (
        <ul className="flex flex-col gap-1.5">
          {sorted.map((r) => {
            const label = r.project ?? r.key
            const cost = Number(r.totalCost ?? 0)
            const pct = maxCost > 0 ? (cost / maxCost) * 100 : 0
            const isUntagged = label === UNTAGGED
            const isSelected = selected === label
            return (
              <li key={label}>
                <button
                  type="button"
                  onClick={() => {
                    setSelected(isSelected ? null : label)
                    setDrillMode('day-model')
                  }}
                  aria-pressed={isSelected}
                  aria-label={`${label} 비용 드릴다운`}
                  className="w-full text-left rounded-lg px-3 py-2 transition-colors"
                  style={{
                    cursor: 'pointer',
                    backgroundColor: isSelected ? 'oklch(95% 0.02 265)' : 'transparent',
                    border: isSelected
                      ? '1px solid var(--color-accent)'
                      : '1px solid transparent',
                  }}
                >
                  <div className="flex items-center justify-between mb-1.5">
                    <span
                      className="text-xs font-medium truncate"
                      style={{ color: 'var(--color-text-primary)', maxWidth: '60%' }}
                    >
                      {label}
                    </span>
                    <span className="text-xs tabular-nums" style={{ color: 'var(--color-text-secondary)' }}>
                      ${cost.toFixed(4)} · {r.eventCount}건
                    </span>
                  </div>
                  <div
                    className="h-1.5 rounded-full overflow-hidden"
                    style={{ backgroundColor: 'oklch(92% 0.01 260)' }}
                  >
                    <div
                      className="h-full rounded-full"
                      style={{
                        width: `${pct}%`,
                        backgroundColor: isUntagged ? 'oklch(70% 0.02 260)' : 'oklch(58% 0.22 265)',
                        transition: 'width var(--duration-normal, 300ms) var(--ease-out-expo, ease)',
                      }}
                    />
                  </div>
                </button>
              </li>
            )
          })}
        </ul>
      )}

      {selected && (
        <div className="mt-5 pt-5" style={{ borderTop: '1px solid var(--color-border)' }}>
          <div className="flex items-center justify-between mb-3">
            <h3 className="text-xs font-semibold" style={{ color: 'var(--color-text-primary)' }}>
              <span style={{ color: 'var(--color-accent)' }}>{selected}</span> 드릴다운
            </h3>
            <div className="flex items-center gap-1.5">
              <div role="group" aria-label="드릴다운 차원 선택" className="flex gap-1">
                {DRILL_MODES.map((m) => {
                  const isActive = drillMode === m.value
                  return (
                    <button
                      key={m.value}
                      type="button"
                      onClick={() => setDrillMode(m.value)}
                      aria-pressed={isActive}
                      className="text-xs rounded-md px-2.5 py-1 transition-colors"
                      style={{
                        cursor: 'pointer',
                        backgroundColor: isActive ? 'var(--color-accent)' : 'transparent',
                        color: isActive ? '#fff' : 'var(--color-text-secondary)',
                        border: '1px solid var(--color-border)',
                      }}
                    >
                      {m.label}
                    </button>
                  )
                })}
              </div>
              <button
                type="button"
                onClick={() => setSelected(null)}
                aria-label="드릴다운 닫기"
                className="text-xs rounded-md px-2 py-1"
                style={{ color: 'var(--color-text-secondary)', border: '1px solid var(--color-border)' }}
              >
                닫기
              </button>
            </div>
          </div>

          {drillMode === 'day-model' ? (
            <DailyModelStackedChart
              rows={drillQuery.data ?? []}
              loading={drillQuery.isLoading}
              error={!!drillQuery.error}
            />
          ) : (
            <UserDrillList query={userDrillQuery} />
          )}
        </div>
      )}
    </section>
  )
}

// 프로젝트 내 유저별 비용 리스트 (project 패턴과 동일한 비례 바 스타일)
function UserDrillList({
  query,
}: {
  query: { data?: UsageAggregateRow[]; isLoading: boolean; error: unknown }
}) {
  const rows: UsageAggregateRow[] = query.data ?? []
  const sorted = [...rows].sort((a, b) => Number(b.totalCost ?? 0) - Number(a.totalCost ?? 0))
  const maxCost = sorted.reduce((m, r) => Math.max(m, Number(r.totalCost ?? 0)), 0)

  if (query.isLoading) return <SkeletonChart />
  if (query.error) {
    return (
      <EmptyState title="데이터 없음" description="데이터를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요." />
    )
  }
  if (sorted.length === 0) {
    return <EmptyState title="데이터 없음" description="이 프로젝트에 귀속 유저 사용량이 없습니다." />
  }

  return (
    <ul className="flex flex-col gap-1.5">
      {sorted.map((r) => {
        const label = r.user == null ? UNATTRIBUTED : `유저 #${r.user}`
        const cost = Number(r.totalCost ?? 0)
        const pct = maxCost > 0 ? (cost / maxCost) * 100 : 0
        const isUnattributed = r.user == null
        return (
          <li key={r.key} className="rounded-lg px-3 py-2">
            <div className="flex items-center justify-between mb-1.5">
              <span
                className="text-xs font-medium truncate"
                style={{ color: 'var(--color-text-primary)', maxWidth: '60%' }}
              >
                {label}
              </span>
              <span className="text-xs tabular-nums" style={{ color: 'var(--color-text-secondary)' }}>
                ${cost.toFixed(4)} · {r.eventCount}건
              </span>
            </div>
            <div className="h-1.5 rounded-full overflow-hidden" style={{ backgroundColor: 'oklch(92% 0.01 260)' }}>
              <div
                className="h-full rounded-full"
                style={{
                  width: `${pct}%`,
                  backgroundColor: isUnattributed ? 'oklch(70% 0.02 260)' : 'oklch(58% 0.22 265)',
                  transition: 'width var(--duration-normal, 300ms) var(--ease-out-expo, ease)',
                }}
              />
            </div>
          </li>
        )
      })}
    </ul>
  )
}
