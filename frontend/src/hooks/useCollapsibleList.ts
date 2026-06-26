// 길어지는 목록을 "상위 N건 + 전체 보기(확장)" 로 접는 공용 훅.
// 예산·알림·이상치 피드가 동일한 상호작용(상위 N → 펼치면 스크롤 캡)을 공유한다 —
// 페이지가 항목 누적에 따라 끝없이 세로로 늘어나는 것을 한 곳에서 막는다.
import { useCallback, useState } from 'react'
import type { CSSProperties } from 'react'

export interface CollapsibleListOptions {
  // 접힘 상태에서 보여줄 최대 건수
  defaultVisible: number
  // 펼쳤을 때 컨테이너 최대 높이(px) — 스크롤로 가둬 페이지가 무한정 길어지지 않게 한다
  maxHeight?: number
}

export interface CollapsibleList<T> {
  visible: T[]
  expanded: boolean
  toggle: () => void
  collapse: () => void
  hiddenCount: number
  canExpand: boolean
  // 펼쳐서 스크롤 캡이 걸렸을 때만 채워지는 컨테이너 스타일(아니면 undefined)
  scrollStyle: CSSProperties | undefined
}

const DEFAULT_MAX_HEIGHT = 440

export function useCollapsibleList<T>(
  items: readonly T[],
  { defaultVisible, maxHeight = DEFAULT_MAX_HEIGHT }: CollapsibleListOptions,
): CollapsibleList<T> {
  const [expanded, setExpanded] = useState(false)

  const toggle = useCallback(() => setExpanded((v) => !v), [])
  const collapse = useCallback(() => setExpanded(false), [])

  const canExpand = items.length > defaultVisible
  const visible = expanded ? items.slice() : items.slice(0, defaultVisible)
  const hiddenCount = items.length - visible.length
  const scrollStyle: CSSProperties | undefined =
    expanded && canExpand ? { maxHeight, overflowY: 'auto', paddingRight: 4 } : undefined

  return { visible, expanded, toggle, collapse, hiddenCount, canExpand, scrollStyle }
}
