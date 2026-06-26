// 비용 이상치 피드 섹션 (기능 ②)
// 예산/예측은 GLOBAL 한도 기준 "후행" 경고지만, 이 섹션은 스코프별(GLOBAL/PROJECT/MODEL)
// 일별 시계열의 trailing-window z-score 로 통계적 급등을 잡아낸다 — GLOBAL 이 한도 이내라도
// 한 모델/프로젝트가 하룻밤 몇 배 뛰면 여기서 표면화된다(설명 가능한 통계, ML 아님).
//
// UX: 목록이 길어지므로 ① z 내림차순 정렬(위험 우선) ② 심각도 필터 칩 ③ 기본 상위 N건만
//     노출 + "전체 보기"로 확장(확장 시 스크롤 캡)으로 한눈에 우선순위를 잡게 한다.
import { useMemo, useState } from 'react'
import type { AnomalyScope, CostAnomaly } from '../api/types'
import { useAnomalies } from '../hooks/useAnomalies'
import { useCollapsibleList } from '../hooks/useCollapsibleList'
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

// 관측치 / baseline 배수 (baseline 0 가드). "▲ N배" 강조용.
function multiplier(observed: number, baseline: number): number | null {
  if (!baseline || baseline <= 0) return null
  return observed / baseline
}

// 스코프 라벨 (배지). GLOBAL 은 키가 없으므로 전체로 표기.
const SCOPE_LABEL: Record<AnomalyScope, string> = {
  GLOBAL: '전체',
  PROJECT: '프로젝트',
  MODEL: '모델',
}

// ── 심각도 티어 (정렬·필터·행 배지의 단일 출처) ───────────────────
// z >= 6: 심각(빨강), 4 <= z < 6: 경고(주황), 3 <= z < 4: 주의(노랑)
type TierKey = 'critical' | 'warning' | 'caution'

interface TierMeta {
  label: string
  color: string // 텍스트/막대 강조색
  bg: string // 배지 배경
}

const TIER_META: Record<TierKey, TierMeta> = {
  critical: { label: '심각', color: 'oklch(58% 0.22 25)', bg: 'oklch(95% 0.05 25)' },
  warning: { label: '경고', color: 'oklch(62% 0.17 75)', bg: 'oklch(95% 0.06 75)' },
  caution: { label: '주의', color: 'oklch(64% 0.13 95)', bg: 'oklch(96% 0.06 95)' },
}

// 칩 노출 순서 (심각 → 주의)
const TIER_ORDER: TierKey[] = ['critical', 'warning', 'caution']

function tierKeyFor(z: number): TierKey {
  if (z >= 6) return 'critical'
  if (z >= 4) return 'warning'
  return 'caution'
}

function severityFor(z: number): TierMeta {
  return TIER_META[tierKeyFor(z)]
}

function scopeKeyLabel(a: CostAnomaly): string {
  if (a.scope === 'GLOBAL') return '전체(GLOBAL)'
  return a.scopeKey ?? SCOPE_LABEL[a.scope]
}

// ── 단일 이상치 행 (피드 아이템) ──────────────────────────────────
function AnomalyRow({ anomaly }: { anomaly: CostAnomaly }) {
  const sev = severityFor(anomaly.zScore)
  const mult = multiplier(anomaly.observed, anomaly.baseline)

  return (
    <article
      className="flex items-center gap-4 rounded-xl px-4 py-3"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        // 카드 보더 + 좌측 심각도 바(longhand 로 left 만 override)로 깊이감
        border: '1px solid var(--color-border)',
        borderLeftWidth: 3,
        borderLeftColor: sev.color,
        boxShadow: 'var(--shadow-card)',
      }}
    >
      {/* 좌: 날짜 + 스코프 */}
      <div className="flex flex-col gap-1 min-w-0">
        <div className="flex items-center gap-2">
          <span
            className="text-xs font-medium px-2 py-0.5 rounded-full shrink-0"
            style={{ backgroundColor: 'var(--color-accent-subtle)', color: 'var(--color-accent)' }}
          >
            {SCOPE_LABEL[anomaly.scope]}
          </span>
          <span
            className="text-sm font-semibold truncate"
            style={{ color: 'var(--color-text-primary)' }}
            title={scopeKeyLabel(anomaly)}
          >
            {scopeKeyLabel(anomaly)}
          </span>
        </div>
        <span className="text-xs tabular-nums" style={{ color: 'var(--color-text-secondary)' }}>
          {anomaly.usageDate}
        </span>
      </div>

      {/* 중: 관측 vs baseline */}
      <div className="flex flex-col items-end gap-0.5 ml-auto text-sm tabular-nums shrink-0">
        <span className="font-semibold" style={{ color: sev.color }}>
          {formatUSD(anomaly.observed)}
        </span>
        <span className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
          평소 {formatUSD(anomaly.baseline)}
        </span>
      </div>

      {/* 우: 배수 + z-score 심각도 배지 */}
      <div className="flex flex-col items-end gap-1 shrink-0" style={{ minWidth: 96 }}>
        {mult != null && (
          <span className="text-sm font-bold tabular-nums" style={{ color: sev.color }}>
            ▲ {mult.toFixed(1)}배
          </span>
        )}
        <span
          className="text-xs font-semibold px-2 py-0.5 rounded-full tabular-nums"
          style={{ backgroundColor: sev.bg, color: sev.color }}
          title="trailing-window z-score (관측치가 평균에서 표준편차의 몇 배 떨어졌는지)"
        >
          {sev.label} · z {anomaly.zScore.toFixed(1)}
        </span>
      </div>
    </article>
  )
}

// 기본 노출 건수 (나머지는 "전체 보기"로 확장) + 확장 시 스크롤 캡 높이(px)
// 필터 칩(FilterChip)·접기 버튼(ShowMoreButton)·접기 로직(useCollapsibleList)은 공용화.
const DEFAULT_VISIBLE = 5
const EXPANDED_MAX_HEIGHT = 440

// ── 섹션 컨테이너 ─────────────────────────────────────────────────
export function AnomalySection() {
  const { data, isLoading, error } = useAnomalies()
  const anomalies = useMemo(() => data ?? [], [data])

  const [tier, setTier] = useState<TierKey | null>(null) // null = 전체

  // z-score 내림차순 — 가장 위험한 이상치부터
  const sorted = useMemo(
    () => [...anomalies].sort((a, b) => b.zScore - a.zScore),
    [anomalies],
  )

  // 티어별 건수 (요약 칩)
  const counts = useMemo(() => {
    const c: Record<TierKey, number> = { critical: 0, warning: 0, caution: 0 }
    for (const a of sorted) c[tierKeyFor(a.zScore)] += 1
    return c
  }, [sorted])

  const filtered = useMemo(
    () => (tier == null ? sorted : sorted.filter((a) => tierKeyFor(a.zScore) === tier)),
    [sorted, tier],
  )

  const { visible, expanded, toggle, collapse, hiddenCount, canExpand, scrollStyle } =
    useCollapsibleList(filtered, { defaultVisible: DEFAULT_VISIBLE, maxHeight: EXPANDED_MAX_HEIGHT })

  // 필터를 바꾸면 펼침 상태는 초기화 (새 목록을 상위 N건부터 다시 보여준다)
  const selectTier = (t: TierKey | null) => {
    setTier((prev) => (prev === t ? prev : t))
    collapse()
  }

  return (
    <section
      className="rounded-xl p-6"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: '1px solid var(--color-border)',
        boxShadow: 'var(--shadow-card)',
      }}
      aria-label="비용 이상치 탐지"
    >
      <div className="flex items-baseline justify-between mb-4">
        <h2 className="text-sm font-semibold" style={{ color: 'var(--color-text-primary)' }}>
          비용 이상치 탐지
        </h2>
        <span className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
          예산이 놓치는 갑작스러운 급등을 통계(z-score)로 포착
        </span>
      </div>

      {/* 요약 + 심각도 필터 칩 (데이터 있을 때만) */}
      {!isLoading && !error && anomalies.length > 0 && (
        <div className="flex items-center gap-2 mb-4 flex-wrap">
          <FilterChip
            label="전체"
            count={anomalies.length}
            active={tier == null}
            activeColor="var(--color-accent)"
            activeBg="var(--color-accent-subtle)"
            onClick={() => selectTier(null)}
          />
          {TIER_ORDER.filter((t) => counts[t] > 0).map((t) => (
            <FilterChip
              key={t}
              label={TIER_META[t].label}
              count={counts[t]}
              active={tier === t}
              activeColor={TIER_META[t].color}
              activeBg={TIER_META[t].bg}
              onClick={() => selectTier(t)}
            />
          ))}
        </div>
      )}

      {isLoading ? (
        <div className="flex flex-col gap-3">
          <SkeletonCard />
          <SkeletonCard />
        </div>
      ) : error ? (
        <ErrorState message="이상치를 불러오지 못했습니다." />
      ) : anomalies.length === 0 ? (
        <EmptyState
          title="이상치 없음"
          description="최근 비용에서 통계적으로 비정상적인 급등이 발견되지 않았습니다."
        />
      ) : filtered.length === 0 ? (
        <p className="text-sm py-6 text-center" style={{ color: 'var(--color-text-secondary)' }}>
          해당 심각도의 이상치가 없습니다.
        </p>
      ) : (
        <>
          <div className="flex flex-col gap-3" style={scrollStyle}>
            {visible.map((a) => (
              <AnomalyRow
                key={`${a.usageDate}-${a.scope}-${a.scopeKey ?? 'GLOBAL'}`}
                anomaly={a}
              />
            ))}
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
