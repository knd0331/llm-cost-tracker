// 길어지는 목록의 "전체 보기 / 접기" 토글 버튼 (예산·알림·이상치 피드 공용).
// 화살표(▾/▴)는 컴포넌트가 붙이고, 호출부는 건수 라벨만 넘긴다.
interface ShowMoreButtonProps {
  expanded: boolean
  onToggle: () => void
  // 접힘 상태 라벨 (예: "전체 12건 보기 (+7)")
  collapsedLabel: string
  // 펼침 상태 라벨 (기본 "접기")
  expandedLabel?: string
}

export function ShowMoreButton({
  expanded,
  onToggle,
  collapsedLabel,
  expandedLabel = '접기',
}: ShowMoreButtonProps) {
  return (
    <button
      type="button"
      onClick={onToggle}
      aria-expanded={expanded}
      className="mt-3 w-full text-xs font-medium py-2 rounded-lg transition-colors hover:opacity-80"
      style={{
        color: 'var(--color-accent)',
        border: '1px solid var(--color-border)',
        backgroundColor: 'transparent',
        cursor: 'pointer',
      }}
    >
      {expanded ? `${expandedLabel} ▴` : `${collapsedLabel} ▾`}
    </button>
  )
}
