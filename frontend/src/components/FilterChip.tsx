// 심각도/상태별 필터 칩 (예산·알림·이상치 피드 공용).
// 활성 시 강조색 배경+보더를, 비활성 시 중립 보더를 쓴다. count 는 우측에 흐리게.
interface FilterChipProps {
  label: string
  count: number
  active: boolean
  activeColor: string
  activeBg: string
  onClick: () => void
}

export function FilterChip({ label, count, active, activeColor, activeBg, onClick }: FilterChipProps) {
  return (
    <button
      type="button"
      onClick={onClick}
      aria-pressed={active}
      className="text-xs font-medium px-2.5 py-1 rounded-full transition-colors"
      style={{
        backgroundColor: active ? activeBg : 'transparent',
        color: active ? activeColor : 'var(--color-text-secondary)',
        border: `1px solid ${active ? activeColor : 'var(--color-border)'}`,
        cursor: 'pointer',
      }}
    >
      {label} <span className="tabular-nums" style={{ opacity: 0.75 }}>{count}</span>
    </button>
  )
}
