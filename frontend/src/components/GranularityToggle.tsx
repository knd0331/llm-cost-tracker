// 시계열 단위(일/주/월) 세그먼트 토글 — 추이·기간×모델·기간×유저 차트를 동시에 제어
import { GRANULARITY_OPTIONS, type Granularity } from '../lib/granularity'

interface GranularityToggleProps {
  value: Granularity
  onChange: (next: Granularity) => void
}

export function GranularityToggle({ value, onChange }: GranularityToggleProps) {
  return (
    <div className="flex items-center gap-1.5" role="group" aria-label="집계 단위 선택">
      <span className="text-xs font-medium" style={{ color: 'var(--color-text-secondary)' }}>
        단위
      </span>
      <div className="flex gap-1">
        {GRANULARITY_OPTIONS.map((opt) => {
          const isActive = value === opt.value
          return (
            <button
              key={opt.value}
              type="button"
              onClick={() => onChange(opt.value)}
              aria-pressed={isActive}
              className="text-xs rounded-md px-2.5 py-1 transition-colors"
              style={{
                cursor: 'pointer',
                backgroundColor: isActive ? 'var(--color-accent)' : 'transparent',
                color: isActive ? '#fff' : 'var(--color-text-secondary)',
                border: '1px solid var(--color-border)',
              }}
            >
              {opt.label}
            </button>
          )
        })}
      </div>
    </div>
  )
}
