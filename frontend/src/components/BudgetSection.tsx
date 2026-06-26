// 예산 목록 + 생성 폼 컴포넌트
import { useMemo, useState } from 'react'
import type { Budget, BudgetCreateRequest, BudgetPeriod } from '../api/types'
import { BUDGET_PERIOD_LABELS, BUDGET_PERIOD_OPTIONS, budgetPeriodLabel } from '../lib/budget'
import { useBudgets, useCreateBudget, useDeleteBudget } from '../hooks/useBudgets'
import { useCollapsibleList } from '../hooks/useCollapsibleList'
import { useAuth } from '../auth/useAuth'
import { EmptyState, ErrorState } from './EmptyState'
import { FilterChip } from './FilterChip'
import { ShowMoreButton } from './ShowMoreButton'
import { SkeletonCard } from './Skeleton'

function formatUSD(amount: number): string {
  return new Intl.NumberFormat('en-US', {
    style: 'currency',
    currency: 'USD',
    minimumFractionDigits: 2,
  }).format(amount)
}

// 예산 주기 라벨/옵션은 ../lib/budget 로 공용화 (BudgetForecastSection 과 공유)

// ── 소진율 상태 티어 (정렬·필터·진행바 색의 단일 출처) ─────────────
// 카드 진행바 색(초과=빨강/경고=주황/정상=accent)과 동일 임계(100%/80%)를 따른다.
type BudgetTierKey = 'over' | 'warn' | 'ok'

const BUDGET_TIER_META: Record<BudgetTierKey, { label: string; color: string; bg: string }> = {
  over: { label: '초과', color: 'var(--color-danger)', bg: 'oklch(95% 0.04 25)' },
  warn: { label: '경고', color: 'var(--color-warning)', bg: 'oklch(96% 0.04 75)' },
  ok: { label: '정상', color: 'var(--color-accent)', bg: 'var(--color-accent-subtle)' },
}

// 칩 노출 순서 (초과 → 정상)
const BUDGET_TIER_ORDER: BudgetTierKey[] = ['over', 'warn', 'ok']

// 소진율 (한도 0 가드). 정렬·티어 분류의 단일 척도.
function budgetUtil(b: Budget): number {
  return b.limitAmount > 0 ? b.accumulatedCost / b.limitAmount : 0
}

function budgetTierKey(util: number): BudgetTierKey {
  if (util >= 1) return 'over'
  if (util >= 0.8) return 'warn'
  return 'ok'
}

// 기본 노출 건수 (나머지는 "전체 보기"로 확장)
const BUDGET_DEFAULT_VISIBLE = 4

interface BudgetCardProps {
  budget: Budget
  onDelete: (id: number) => void
  deleting: boolean
  canManage: boolean
}

function BudgetCard({ budget, onDelete, deleting, canManage }: BudgetCardProps) {
  const accumulated = budget.accumulatedCost
  const pct = budget.limitAmount > 0
    ? Math.min((accumulated / budget.limitAmount) * 100, 100)
    : 0
  const isCritical = pct >= 100
  const isWarn = pct >= 80 && !isCritical
  const barColor = isCritical
    ? 'var(--color-danger)'
    : isWarn
    ? 'var(--color-warning)'
    : 'var(--color-accent)'

  return (
    <article
      className="rounded-xl px-5 py-4 flex flex-col gap-3 transition-shadow hover:shadow-md"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: `1px solid ${isCritical ? 'var(--color-danger)' : 'var(--color-border)'}`,
        boxShadow: 'var(--shadow-card)',
      }}
    >
      <div className="flex items-start justify-between gap-2">
        <div>
          <div className="flex items-center gap-2">
            {/* 목록에는 활성 예산만 내려오므로(GET /budgets) 범위 배지만 표시한다 */}
            <span
              className="text-xs font-medium px-2 py-0.5 rounded-full"
              style={{
                backgroundColor: 'var(--color-accent-subtle)',
                color: 'var(--color-accent)',
              }}
            >
              {budget.scope === 'GLOBAL' ? '전체' : budget.projectTag ?? 'PROJECT'}
            </span>
          </div>
          <p className="text-lg font-bold mt-1" style={{ color: 'var(--color-text-primary)' }}>
            {formatUSD(budget.limitAmount)}
            <span className="text-xs font-normal ml-1" style={{ color: 'var(--color-text-secondary)' }}>
              / {budgetPeriodLabel(budget.period)}
            </span>
          </p>
        </div>
        {canManage && (
          <button
            onClick={() => onDelete(budget.id)}
            disabled={deleting}
            aria-label="예산 삭제"
            className="text-xs px-3 py-1.5 rounded-lg transition-colors"
            style={{
              color: 'var(--color-danger)',
              border: '1px solid oklch(88% 0.04 25)',
              backgroundColor: 'transparent',
              cursor: deleting ? 'not-allowed' : 'pointer',
            }}
            onMouseEnter={(e) => {
              if (!deleting) (e.currentTarget as HTMLButtonElement).style.backgroundColor = 'oklch(98% 0.01 25)'
            }}
            onMouseLeave={(e) => {
              (e.currentTarget as HTMLButtonElement).style.backgroundColor = 'transparent'
            }}
          >
            삭제
          </button>
        )}
      </div>

      <div>
        <div className="flex justify-between text-xs mb-1" style={{ color: 'var(--color-text-secondary)' }}>
          <span>{formatUSD(accumulated)}</span>
          <span>{pct.toFixed(1)}%</span>
        </div>
        <div
          className="h-1.5 rounded-full overflow-hidden"
          style={{ backgroundColor: 'var(--color-border)' }}
          role="progressbar"
          aria-valuenow={pct}
          aria-valuemin={0}
          aria-valuemax={100}
        >
          <div
            className="h-full rounded-full transition-all duration-500"
            style={{ width: `${pct}%`, backgroundColor: barColor }}
          />
        </div>
      </div>
    </article>
  )
}

const DEFAULT_FORM: BudgetCreateRequest = {
  scope: 'GLOBAL',
  projectTag: '',
  period: 'MONTHLY',
  limitAmount: 100,
  currency: 'USD',
}

function CreateBudgetForm({ onClose }: { onClose: () => void }) {
  const [form, setForm] = useState<BudgetCreateRequest>(DEFAULT_FORM)
  const { mutate, isPending, error } = useCreateBudget()

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    const payload: BudgetCreateRequest = {
      ...form,
      projectTag: form.scope === 'PROJECT' ? form.projectTag : undefined,
    }
    mutate(payload, { onSuccess: onClose })
  }

  const inputStyle: React.CSSProperties = {
    backgroundColor: 'var(--color-surface)',
    border: '1px solid var(--color-border)',
    color: 'var(--color-text-primary)',
    borderRadius: '0.5rem',
    padding: '0.5rem 0.75rem',
    fontSize: '0.875rem',
    width: '100%',
    outline: 'none',
  }

  const labelStyle: React.CSSProperties = {
    fontSize: '0.75rem',
    fontWeight: 500,
    color: 'var(--color-text-secondary)',
    display: 'block',
    marginBottom: '0.375rem',
  }

  return (
    <form
      onSubmit={handleSubmit}
      className="rounded-xl p-5 flex flex-col gap-4"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: '1px solid var(--color-accent)',
        boxShadow: 'var(--shadow-card)',
      }}
    >
      <h3 className="text-sm font-semibold" style={{ color: 'var(--color-text-primary)' }}>
        새 예산 설정
      </h3>

      {error && <ErrorState message={(error as Error).message} />}

      <div className="grid grid-cols-2 gap-3">
        <div>
          <label style={labelStyle}>범위</label>
          <select
            value={form.scope}
            onChange={(e) => setForm({ ...form, scope: e.target.value as 'GLOBAL' | 'PROJECT' })}
            style={inputStyle}
          >
            <option value="GLOBAL">전체</option>
            <option value="PROJECT">프로젝트</option>
          </select>
        </div>

        <div>
          <label style={labelStyle}>주기</label>
          <select
            value={form.period}
            onChange={(e) => setForm({ ...form, period: e.target.value as BudgetPeriod })}
            style={inputStyle}
          >
            {BUDGET_PERIOD_OPTIONS.map((p) => (
              <option key={p} value={p}>
                {BUDGET_PERIOD_LABELS[p]}
              </option>
            ))}
          </select>
        </div>

        {form.scope === 'PROJECT' && (
          <div>
            <label style={labelStyle}>프로젝트 태그</label>
            <input
              type="text"
              value={form.projectTag ?? ''}
              onChange={(e) => setForm({ ...form, projectTag: e.target.value })}
              placeholder="예: my-project"
              required
              style={inputStyle}
            />
          </div>
        )}

        <div>
          <label style={labelStyle}>한도 금액 (USD)</label>
          <input
            type="number"
            min={0.01}
            step={0.01}
            value={form.limitAmount}
            onChange={(e) => setForm({ ...form, limitAmount: parseFloat(e.target.value) || 0 })}
            required
            style={inputStyle}
          />
        </div>
      </div>

      <div className="flex gap-2 justify-end">
        <button
          type="button"
          onClick={onClose}
          className="text-sm px-4 py-2 rounded-lg"
          style={{
            color: 'var(--color-text-secondary)',
            border: '1px solid var(--color-border)',
            backgroundColor: 'transparent',
            cursor: 'pointer',
          }}
        >
          취소
        </button>
        <button
          type="submit"
          disabled={isPending}
          className="text-sm px-4 py-2 rounded-lg font-medium transition-opacity"
          style={{
            backgroundColor: 'var(--color-accent)',
            color: 'white',
            border: 'none',
            cursor: isPending ? 'not-allowed' : 'pointer',
            opacity: isPending ? 0.7 : 1,
          }}
        >
          {isPending ? '저장 중…' : '저장'}
        </button>
      </div>
    </form>
  )
}

export function BudgetSection() {
  const { isAdmin } = useAuth()
  const { data, isLoading, error } = useBudgets()
  const { mutate: deleteBudget, isPending: deleting } = useDeleteBudget()
  const [showForm, setShowForm] = useState(false)
  const [tier, setTier] = useState<BudgetTierKey | null>(null) // null = 전체

  const budgets = useMemo(() => data ?? [], [data])

  // 소진율 내림차순 — 한도에 임박/초과한 예산을 위로
  const sorted = useMemo(
    () => [...budgets].sort((a, b) => budgetUtil(b) - budgetUtil(a)),
    [budgets],
  )

  // 상태 티어별 건수 (요약 칩)
  const counts = useMemo(() => {
    const c: Record<BudgetTierKey, number> = { over: 0, warn: 0, ok: 0 }
    for (const b of sorted) c[budgetTierKey(budgetUtil(b))] += 1
    return c
  }, [sorted])

  const filtered = useMemo(
    () => (tier == null ? sorted : sorted.filter((b) => budgetTierKey(budgetUtil(b)) === tier)),
    [sorted, tier],
  )

  const { visible, expanded, toggle, collapse, hiddenCount, canExpand, scrollStyle } =
    useCollapsibleList(filtered, { defaultVisible: BUDGET_DEFAULT_VISIBLE })

  // 필터를 바꾸면 펼침 상태는 초기화 (새 목록을 상위 N건부터 다시 보여준다)
  const selectTier = (t: BudgetTierKey | null) => {
    setTier((prev) => (prev === t ? prev : t))
    collapse()
  }

  const hasBudgets = !isLoading && !error && budgets.length > 0

  return (
    <section aria-label="예산 관리">
      <div className="flex items-center justify-between mb-4">
        <h2 className="text-base font-semibold" style={{ color: 'var(--color-text-primary)' }}>
          예산
        </h2>
        {isAdmin ? (
          !showForm && (
            <button
              onClick={() => setShowForm(true)}
              className="text-xs px-3 py-1.5 rounded-lg font-medium transition-opacity hover:opacity-80"
              style={{
                backgroundColor: 'var(--color-accent)',
                color: 'white',
                border: 'none',
                cursor: 'pointer',
              }}
            >
              + 새 예산
            </button>
          )
        ) : (
          <span className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
            관리자만 편집 가능
          </span>
        )}
      </div>

      {isAdmin && showForm && (
        <div className="mb-4">
          <CreateBudgetForm onClose={() => setShowForm(false)} />
        </div>
      )}

      {/* 요약 + 소진율 상태 필터 칩 (데이터 있을 때만) */}
      {hasBudgets && (
        <div className="flex items-center gap-2 mb-4 flex-wrap">
          <FilterChip
            label="전체"
            count={budgets.length}
            active={tier == null}
            activeColor="var(--color-accent)"
            activeBg="var(--color-accent-subtle)"
            onClick={() => selectTier(null)}
          />
          {BUDGET_TIER_ORDER.filter((t) => counts[t] > 0).map((t) => (
            <FilterChip
              key={t}
              label={BUDGET_TIER_META[t].label}
              count={counts[t]}
              active={tier === t}
              activeColor={BUDGET_TIER_META[t].color}
              activeBg={BUDGET_TIER_META[t].bg}
              onClick={() => selectTier(t)}
            />
          ))}
        </div>
      )}

      {isLoading ? (
        <div className="grid gap-3 mt-4">
          <SkeletonCard />
          <SkeletonCard />
        </div>
      ) : error ? (
        <ErrorState message="예산을 불러오지 못했습니다." />
      ) : budgets.length === 0 ? (
        <div className="mt-4">
          <EmptyState
            title="예산 없음"
            description="+ 새 예산 버튼으로 예산을 설정하세요."
          />
        </div>
      ) : filtered.length === 0 ? (
        <p className="text-sm py-6 text-center" style={{ color: 'var(--color-text-secondary)' }}>
          해당 상태의 예산이 없습니다.
        </p>
      ) : (
        <>
          <div className="grid gap-3" style={scrollStyle}>
            {visible.map((b) => (
              <BudgetCard
                key={b.id}
                budget={b}
                onDelete={(id) => deleteBudget(id)}
                deleting={deleting}
                canManage={isAdmin}
              />
            ))}
          </div>

          {canExpand && (
            <ShowMoreButton
              expanded={expanded}
              onToggle={toggle}
              collapsedLabel={`전체 ${filtered.length}개 보기 (+${hiddenCount})`}
            />
          )}
        </>
      )}
    </section>
  )
}
