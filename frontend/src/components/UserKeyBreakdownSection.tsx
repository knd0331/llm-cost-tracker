// 유저 → 키 계층 비용 귀속 — 단일 groupBy=user,apiKey 쿼리
// 유저 행(비용 내림차순)을 펼치면 그 유저가 보유한 API 키별 비용·건수를 본다.
import { useMemo, useState } from 'react'
import type { UsageAggregateRow } from '../api/types'
import { useCostByUserApiKey } from '../hooks/useUsage'
import { EmptyState } from './EmptyState'
import { SkeletonChart } from './Skeleton'

interface UserKeyBreakdownSectionProps {
  from: string
  to: string
  tz: string
}

// api_key_id / user_id 가 NULL 인(미귀속·레거시) 이벤트의 라벨
const UNATTRIBUTED = '(미귀속)'
const ACCENT_BAR = 'oklch(58% 0.22 265)'
const MUTED_BAR = 'oklch(70% 0.02 260)'
const TRACK_BG = 'oklch(92% 0.01 260)'

interface KeyNode {
  apiKey: string | null
  cost: number
  eventCount: number
}

interface UserNode {
  user: string | null
  groupKey: string // 안정적 React key (null 유저도 구분)
  cost: number
  eventCount: number
  keys: KeyNode[]
}

function userLabel(user: string | null): string {
  return user == null ? UNATTRIBUTED : `유저 #${user}`
}

function keyLabel(apiKey: string | null): string {
  return apiKey == null ? UNATTRIBUTED : `API 키 #${apiKey}`
}

/**
 * 평면 user,apiKey 행을 유저 → 키 트리로 묶는다.
 * - 유저는 총비용 내림차순, 각 유저 내 키도 비용 내림차순 정렬
 * - null 유저/키는 별도 버킷으로 보존 ((미귀속) 표시)
 */
function buildTree(rows: UsageAggregateRow[]): UserNode[] {
  const byUser = new Map<string, UserNode>()

  for (const r of rows) {
    const groupKey = r.user ?? '__null__'
    let node = byUser.get(groupKey)
    if (!node) {
      node = { user: r.user, groupKey, cost: 0, eventCount: 0, keys: [] }
      byUser.set(groupKey, node)
    }
    const cost = Number(r.totalCost ?? 0)
    const count = Number(r.eventCount ?? 0)
    node.cost += cost
    node.eventCount += count
    node.keys.push({ apiKey: r.apiKey, cost, eventCount: count })
  }

  const users = [...byUser.values()]
  for (const u of users) {
    u.keys.sort((a, b) => b.cost - a.cost)
  }
  users.sort((a, b) => b.cost - a.cost)
  return users
}

export function UserKeyBreakdownSection({ from, to, tz }: UserKeyBreakdownSectionProps) {
  const query = useCostByUserApiKey({ from, to, tz })
  const tree = useMemo(() => buildTree(query.data ?? []), [query.data])
  const maxCost = useMemo(() => tree.reduce((m, u) => Math.max(m, u.cost), 0), [tree])

  const [expanded, setExpanded] = useState<Set<string>>(new Set())
  const toggle = (groupKey: string) =>
    setExpanded((prev) => {
      const next = new Set(prev)
      if (next.has(groupKey)) next.delete(groupKey)
      else next.add(groupKey)
      return next
    })

  return (
    <section
      className="rounded-xl p-6"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: '1px solid var(--color-border)',
        boxShadow: 'var(--shadow-card)',
      }}
      aria-label="유저 → 키별 비용 귀속"
    >
      <div className="flex items-baseline justify-between mb-5">
        <h2 className="text-sm font-semibold" style={{ color: 'var(--color-text-primary)' }}>
          유저 → 키별 비용 귀속
        </h2>
        <span className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
          유저 행을 누르면 보유 키로 펼침
        </span>
      </div>

      {query.isLoading ? (
        <SkeletonChart />
      ) : query.error ? (
        <EmptyState title="데이터 없음" description="데이터를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요." />
      ) : tree.length === 0 ? (
        <EmptyState title="데이터 없음" description="선택한 기간에 귀속 사용량이 없습니다." />
      ) : (
        <ul className="flex flex-col gap-1.5">
          {tree.map((u) => {
            const pct = maxCost > 0 ? (u.cost / maxCost) * 100 : 0
            const isUnattributed = u.user == null
            const isOpen = expanded.has(u.groupKey)
            const singleKey = u.keys.length <= 1
            // 키가 0~1개면 펼칠 게 없으므로 행 자체를 정적으로 렌더(접근성: 버튼이 아닌 div)
            const label = userLabel(u.user)
            const barColor = isUnattributed ? MUTED_BAR : ACCENT_BAR

            const headerInner = (
              <>
                <div className="flex items-center justify-between mb-1.5">
                  <span
                    className="flex items-center gap-1.5 text-xs font-medium truncate"
                    style={{ color: 'var(--color-text-primary)', maxWidth: '60%' }}
                  >
                    {!singleKey && (
                      <span
                        aria-hidden="true"
                        className="inline-block"
                        style={{
                          color: 'var(--color-text-secondary)',
                          transform: isOpen ? 'rotate(90deg)' : 'rotate(0deg)',
                          transition: 'transform var(--duration-fast, 150ms) var(--ease-out-expo, ease)',
                        }}
                      >
                        ▸
                      </span>
                    )}
                    {label}
                  </span>
                  <span
                    className="text-xs tabular-nums"
                    style={{ color: 'var(--color-text-secondary)' }}
                  >
                    ${u.cost.toFixed(4)} · {u.eventCount}건
                    {!singleKey && (
                      <span style={{ marginLeft: 6, opacity: 0.7 }}>· 키 {u.keys.length}</span>
                    )}
                  </span>
                </div>
                <div className="h-1.5 rounded-full overflow-hidden" style={{ backgroundColor: TRACK_BG }}>
                  <div
                    className="h-full rounded-full"
                    style={{
                      width: `${pct}%`,
                      backgroundColor: barColor,
                      transition: 'width var(--duration-normal, 300ms) var(--ease-out-expo, ease)',
                    }}
                  />
                </div>
              </>
            )

            return (
              <li key={u.groupKey}>
                {singleKey ? (
                  // 유저가 키를 1개 이하로 보유 → 펼침 없이 단일 행으로 깔끔히 렌더
                  <div className="rounded-lg px-3 py-2">
                    {headerInner}
                    {u.keys.length === 1 && u.keys[0].apiKey != null && (
                      <p
                        className="text-[11px] mt-1 truncate"
                        style={{ color: 'var(--color-text-secondary)' }}
                      >
                        {keyLabel(u.keys[0].apiKey)}
                      </p>
                    )}
                  </div>
                ) : (
                  <button
                    type="button"
                    onClick={() => toggle(u.groupKey)}
                    aria-expanded={isOpen}
                    aria-label={`${label} 보유 키 ${isOpen ? '접기' : '펼치기'}`}
                    className="w-full text-left rounded-lg px-3 py-2 transition-colors"
                    style={{
                      cursor: 'pointer',
                      backgroundColor: isOpen ? 'oklch(95% 0.02 265)' : 'transparent',
                      border: isOpen ? '1px solid var(--color-accent)' : '1px solid transparent',
                    }}
                  >
                    {headerInner}
                  </button>
                )}

                {!singleKey && isOpen && (
                  <ul
                    className="mt-1.5 ml-4 pl-3 flex flex-col gap-1.5"
                    style={{ borderLeft: '1px solid var(--color-border)' }}
                  >
                    {u.keys.map((k) => {
                      const keyPct = u.cost > 0 ? (k.cost / u.cost) * 100 : 0
                      const isKeyUnattr = k.apiKey == null
                      return (
                        <li key={k.apiKey ?? '__null_key__'} className="px-1 py-0.5">
                          <div className="flex items-center justify-between mb-1">
                            <span
                              className="text-[11px] font-medium truncate"
                              style={{ color: 'var(--color-text-primary)', maxWidth: '60%' }}
                            >
                              {keyLabel(k.apiKey)}
                            </span>
                            <span
                              className="text-[11px] tabular-nums"
                              style={{ color: 'var(--color-text-secondary)' }}
                            >
                              ${k.cost.toFixed(4)} · {k.eventCount}건
                            </span>
                          </div>
                          <div
                            className="h-1 rounded-full overflow-hidden"
                            style={{ backgroundColor: TRACK_BG }}
                          >
                            <div
                              className="h-full rounded-full"
                              style={{
                                width: `${keyPct}%`,
                                backgroundColor: isKeyUnattr ? MUTED_BAR : 'oklch(65% 0.18 265)',
                                transition:
                                  'width var(--duration-normal, 300ms) var(--ease-out-expo, ease)',
                              }}
                            />
                          </div>
                        </li>
                      )
                    })}
                  </ul>
                )}
              </li>
            )
          })}
        </ul>
      )}
    </section>
  )
}
