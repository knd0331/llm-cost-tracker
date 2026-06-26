// 알림 목록 테이블 — 예산 임계 초과 시 누적되는 감사 피드.
// 누적될수록 길어지므로 ① 최신순 정렬 ② 수준 필터 칩 ③ 상위 N건 + 전체 보기(스크롤 캡)로 가둔다.
import { useMemo, useState } from 'react'
import type { Alert, AlertLevel } from '../api/types'
import { useAlerts } from '../hooks/useAlerts'
import { useCollapsibleList } from '../hooks/useCollapsibleList'
import { EmptyState, ErrorState } from './EmptyState'
import { FilterChip } from './FilterChip'
import { ShowMoreButton } from './ShowMoreButton'
import { Skeleton } from './Skeleton'

function formatDate(str: string): string {
  return new Date(str).toLocaleString('ko-KR', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  })
}

function formatPeriodStart(str: string): string {
  return new Date(str).toLocaleDateString('ko-KR', {
    year: 'numeric',
    month: 'long',
  })
}

// ── 수준 티어 (정렬·필터·배지의 단일 출처) ──────────────────────────
// CRITICAL=초과(빨강), WARN=경고(주황). LevelBadge 의 색/라벨과 일치시킨다.
type AlertTierKey = 'critical' | 'warn'

const ALERT_TIER_META: Record<AlertTierKey, { label: string; color: string; bg: string }> = {
  critical: { label: '초과', color: 'var(--color-danger)', bg: 'oklch(95% 0.04 25)' },
  warn: { label: '경고', color: 'var(--color-warning)', bg: 'oklch(96% 0.04 75)' },
}

// 칩 노출 순서 (초과 → 경고)
const ALERT_TIER_ORDER: AlertTierKey[] = ['critical', 'warn']

function alertTierKey(level: AlertLevel): AlertTierKey {
  return level === 'CRITICAL' ? 'critical' : 'warn'
}

// 기본 노출 건수 (나머지는 "전체 보기"로 확장)
const ALERTS_DEFAULT_VISIBLE = 6

function LevelBadge({ level }: { level: Alert['level'] }) {
  const isCritical = level === 'CRITICAL'
  return (
    <span
      className="inline-flex items-center gap-1 text-xs font-semibold px-2 py-0.5 rounded-full"
      style={{
        backgroundColor: isCritical ? 'oklch(95% 0.04 25)' : 'oklch(96% 0.04 75)',
        color: isCritical ? 'var(--color-danger)' : 'var(--color-warning)',
      }}
    >
      <span
        className="w-1.5 h-1.5 rounded-full"
        style={{ backgroundColor: isCritical ? 'var(--color-danger)' : 'var(--color-warning)' }}
      />
      {isCritical ? '초과' : '경고'}
    </span>
  )
}

export function AlertsTable() {
  const { data, isLoading, error } = useAlerts()
  const [tier, setTier] = useState<AlertTierKey | null>(null) // null = 전체

  const alerts = useMemo(() => data ?? [], [data])

  // 최신순 — 발생 시각 내림차순(동시각이면 id 내림차순). 누적 피드는 최근 알림을 먼저.
  const sorted = useMemo(
    () =>
      [...alerts].sort(
        (a, b) => new Date(b.firedAt).getTime() - new Date(a.firedAt).getTime() || b.id - a.id,
      ),
    [alerts],
  )

  // 수준별 건수 (요약 칩)
  const counts = useMemo(() => {
    const c: Record<AlertTierKey, number> = { critical: 0, warn: 0 }
    for (const a of sorted) c[alertTierKey(a.level)] += 1
    return c
  }, [sorted])

  const filtered = useMemo(
    () => (tier == null ? sorted : sorted.filter((a) => alertTierKey(a.level) === tier)),
    [sorted, tier],
  )

  const { visible, expanded, toggle, collapse, hiddenCount, canExpand, scrollStyle } =
    useCollapsibleList(filtered, { defaultVisible: ALERTS_DEFAULT_VISIBLE })

  // 필터를 바꾸면 펼침 상태는 초기화 (새 목록을 상위 N건부터 다시 보여준다)
  const selectTier = (t: AlertTierKey | null) => {
    setTier((prev) => (prev === t ? prev : t))
    collapse()
  }

  const hasAlerts = !isLoading && !error && alerts.length > 0

  return (
    <section aria-label="알림 목록">
      <h2 className="text-base font-semibold mb-4" style={{ color: 'var(--color-text-primary)' }}>
        알림
      </h2>

      {/* 요약 + 수준 필터 칩 (데이터 있을 때만) */}
      {hasAlerts && (
        <div className="flex items-center gap-2 mb-4 flex-wrap">
          <FilterChip
            label="전체"
            count={alerts.length}
            active={tier == null}
            activeColor="var(--color-accent)"
            activeBg="var(--color-accent-subtle)"
            onClick={() => selectTier(null)}
          />
          {ALERT_TIER_ORDER.filter((t) => counts[t] > 0).map((t) => (
            <FilterChip
              key={t}
              label={ALERT_TIER_META[t].label}
              count={counts[t]}
              active={tier === t}
              activeColor={ALERT_TIER_META[t].color}
              activeBg={ALERT_TIER_META[t].bg}
              onClick={() => selectTier(t)}
            />
          ))}
        </div>
      )}

      {isLoading ? (
        <div className="rounded-xl overflow-hidden" style={{ border: '1px solid var(--color-border)' }}>
          {[0, 1, 2].map((i) => (
            <div key={i} className="px-5 py-4 flex gap-4" style={{ borderBottom: '1px solid var(--color-border)' }}>
              <Skeleton className="h-4 w-16" />
              <Skeleton className="h-4 w-32" />
              <Skeleton className="h-4 w-24 ml-auto" />
            </div>
          ))}
        </div>
      ) : error ? (
        <ErrorState message="알림을 불러오지 못했습니다." />
      ) : alerts.length === 0 ? (
        <EmptyState
          title="알림 없음"
          description="예산 임계를 초과하면 여기에 알림이 표시됩니다."
          icon={
            <svg width="20" height="20" viewBox="0 0 24 24" fill="none"
              stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round"
              style={{ color: 'var(--color-accent)' }}>
              <path d="M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9" />
              <path d="M13.73 21a2 2 0 0 1-3.46 0" />
            </svg>
          }
        />
      ) : filtered.length === 0 ? (
        <p className="text-sm py-6 text-center" style={{ color: 'var(--color-text-secondary)' }}>
          해당 수준의 알림이 없습니다.
        </p>
      ) : (
        <>
          <div
            className="rounded-xl overflow-hidden"
            style={{ border: '1px solid var(--color-border)', boxShadow: 'var(--shadow-card)', ...scrollStyle }}
          >
            <table className="w-full text-sm" role="table">
              <thead>
                <tr>
                  {['수준', '예산 ID', '기간 시작', '발생 시각'].map((col) => (
                    <th
                      key={col}
                      className="text-left px-5 py-3 text-xs font-medium"
                      style={{
                        color: 'var(--color-text-secondary)',
                        backgroundColor: 'var(--color-surface)',
                        borderBottom: '1px solid var(--color-border)',
                        position: 'sticky',
                        top: 0,
                        zIndex: 1,
                      }}
                    >
                      {col}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {visible.map((alert, i) => (
                  <tr
                    key={alert.id}
                    style={{
                      backgroundColor: 'var(--color-surface-raised)',
                      borderBottom: i < visible.length - 1 ? '1px solid var(--color-border)' : 'none',
                    }}
                    className="transition-colors"
                    onMouseEnter={(e) => {
                      (e.currentTarget as HTMLTableRowElement).style.backgroundColor = 'var(--color-surface)'
                    }}
                    onMouseLeave={(e) => {
                      (e.currentTarget as HTMLTableRowElement).style.backgroundColor = 'var(--color-surface-raised)'
                    }}
                  >
                    <td className="px-5 py-3">
                      <LevelBadge level={alert.level} />
                    </td>
                    <td className="px-5 py-3 font-mono text-xs" style={{ color: 'var(--color-text-secondary)' }}>
                      #{alert.budgetId}
                    </td>
                    <td className="px-5 py-3 text-xs" style={{ color: 'var(--color-text-secondary)' }}>
                      {formatPeriodStart(alert.periodStart)}
                    </td>
                    <td className="px-5 py-3 text-xs" style={{ color: 'var(--color-text-secondary)' }}>
                      {formatDate(alert.firedAt)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          {canExpand && (
            <ShowMoreButton
              expanded={expanded}
              onToggle={toggle}
              collapsedLabel={`전체 ${filtered.length}건 보기 (+${hiddenCount})`}
            />
          )}
        </>
      )}
    </section>
  )
}
