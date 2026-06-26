// useCollapsibleList 훅 단위 테스트
import { describe, it, expect } from 'vitest'
import { renderHook, act } from '@testing-library/react'
import { useCollapsibleList } from '../useCollapsibleList'

const ITEMS = ['a', 'b', 'c', 'd', 'e', 'f', 'g'] as const

describe('useCollapsibleList — 항목이 defaultVisible 이하일 때', () => {
  it('canExpand 가 false 이고 모든 항목을 노출한다', () => {
    const { result } = renderHook(() =>
      useCollapsibleList(['x', 'y'], { defaultVisible: 5 }),
    )
    expect(result.current.canExpand).toBe(false)
    expect(result.current.visible).toHaveLength(2)
    expect(result.current.hiddenCount).toBe(0)
  })
})

describe('useCollapsibleList — 항목이 defaultVisible 초과일 때', () => {
  it('초기에 defaultVisible 만큼만 노출하고 hiddenCount 를 계산한다', () => {
    const { result } = renderHook(() =>
      useCollapsibleList(ITEMS, { defaultVisible: 3 }),
    )
    expect(result.current.canExpand).toBe(true)
    expect(result.current.visible).toHaveLength(3)
    expect(result.current.hiddenCount).toBe(4)
  })

  it('toggle() 로 펼치면 전체 항목이 노출된다', () => {
    const { result } = renderHook(() =>
      useCollapsibleList(ITEMS, { defaultVisible: 3 }),
    )
    act(() => result.current.toggle())
    expect(result.current.expanded).toBe(true)
    expect(result.current.visible).toHaveLength(ITEMS.length)
    expect(result.current.hiddenCount).toBe(0)
  })

  it('toggle() 두 번 호출하면 다시 접힌다', () => {
    const { result } = renderHook(() =>
      useCollapsibleList(ITEMS, { defaultVisible: 3 }),
    )
    act(() => result.current.toggle())
    act(() => result.current.toggle())
    expect(result.current.expanded).toBe(false)
    expect(result.current.visible).toHaveLength(3)
  })

  it('collapse() 로 펼침 상태를 닫는다', () => {
    const { result } = renderHook(() =>
      useCollapsibleList(ITEMS, { defaultVisible: 3 }),
    )
    act(() => result.current.toggle())
    act(() => result.current.collapse())
    expect(result.current.expanded).toBe(false)
  })

  it('펼친 상태에서 scrollStyle 이 채워진다', () => {
    const { result } = renderHook(() =>
      useCollapsibleList(ITEMS, { defaultVisible: 3, maxHeight: 300 }),
    )
    act(() => result.current.toggle())
    expect(result.current.scrollStyle).toMatchObject({
      maxHeight: 300,
      overflowY: 'auto',
    })
  })

  it('접힌 상태에서 scrollStyle 이 undefined 다', () => {
    const { result } = renderHook(() =>
      useCollapsibleList(ITEMS, { defaultVisible: 3 }),
    )
    expect(result.current.scrollStyle).toBeUndefined()
  })
})
