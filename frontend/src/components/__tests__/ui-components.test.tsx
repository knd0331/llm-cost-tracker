// FilterChip · ShowMoreButton 공용 UI 컴포넌트 렌더 테스트
import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { FilterChip } from '../FilterChip'
import { ShowMoreButton } from '../ShowMoreButton'

// ── FilterChip ─────────────────────────────────────────────────────────────

describe('FilterChip', () => {
  const baseProps = {
    label: '경고',
    count: 3,
    activeColor: '#f00',
    activeBg: '#fee',
    onClick: vi.fn(),
  }

  it('라벨과 count 를 렌더한다', () => {
    render(<FilterChip {...baseProps} active={false} />)
    expect(screen.getByRole('button')).toHaveTextContent('경고')
    expect(screen.getByRole('button')).toHaveTextContent('3')
  })

  it('active=true 이면 aria-pressed 가 true 다', () => {
    render(<FilterChip {...baseProps} active={true} />)
    expect(screen.getByRole('button')).toHaveAttribute('aria-pressed', 'true')
  })

  it('active=false 이면 aria-pressed 가 false 다', () => {
    render(<FilterChip {...baseProps} active={false} />)
    expect(screen.getByRole('button')).toHaveAttribute('aria-pressed', 'false')
  })

  it('클릭 시 onClick 이 호출된다', async () => {
    const onClick = vi.fn()
    render(<FilterChip {...baseProps} active={false} onClick={onClick} />)
    await userEvent.click(screen.getByRole('button'))
    expect(onClick).toHaveBeenCalledTimes(1)
  })
})

// ── ShowMoreButton ──────────────────────────────────────────────────────────

describe('ShowMoreButton', () => {
  it('접힌 상태에서 collapsedLabel 과 ▾ 를 렌더한다', () => {
    render(
      <ShowMoreButton
        expanded={false}
        onToggle={vi.fn()}
        collapsedLabel="전체 7건 보기 (+4)"
      />,
    )
    expect(screen.getByRole('button')).toHaveTextContent('전체 7건 보기 (+4) ▾')
    expect(screen.getByRole('button')).toHaveAttribute('aria-expanded', 'false')
  })

  it('펼침 상태에서 expandedLabel 과 ▴ 를 렌더한다', () => {
    render(
      <ShowMoreButton
        expanded={true}
        onToggle={vi.fn()}
        collapsedLabel="전체 7건 보기 (+4)"
        expandedLabel="접기"
      />,
    )
    expect(screen.getByRole('button')).toHaveTextContent('접기 ▴')
    expect(screen.getByRole('button')).toHaveAttribute('aria-expanded', 'true')
  })

  it('expandedLabel 기본값은 "접기" 다', () => {
    render(
      <ShowMoreButton expanded={true} onToggle={vi.fn()} collapsedLabel="더 보기" />,
    )
    expect(screen.getByRole('button')).toHaveTextContent('접기 ▴')
  })

  it('클릭 시 onToggle 이 호출된다', async () => {
    const onToggle = vi.fn()
    render(
      <ShowMoreButton expanded={false} onToggle={onToggle} collapsedLabel="더 보기" />,
    )
    await userEvent.click(screen.getByRole('button'))
    expect(onToggle).toHaveBeenCalledTimes(1)
  })
})
