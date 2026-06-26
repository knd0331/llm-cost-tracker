// 기간 + 프로젝트 필터 바 (날짜 프리셋 포함)

interface FilterState {
  from: string
  to: string
  project: string
}

interface FilterBarProps {
  value: FilterState
  onChange: (next: FilterState) => void
}

const inputStyle: React.CSSProperties = {
  backgroundColor: 'var(--color-surface-raised)',
  border: '1px solid var(--color-border)',
  color: 'var(--color-text-primary)',
  borderRadius: '0.5rem',
  padding: '0.375rem 0.625rem',
  fontSize: '0.8125rem',
  outline: 'none',
}

// 로컬 날짜 필드로 YYYY-MM-DD 생성 (toISOString 은 KST 에서 하루 당겨지므로 사용 안 함)
function fmt(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

interface Preset {
  label: string
  range: () => { from: string; to: string }
}

// 모든 범위는 로컬(KST) 자정 경계 기준. client.ts 가 ISO datetime 으로 다시 변환한다.
const PRESETS: Preset[] = [
  {
    label: '최근 7일',
    range: () => {
      const now = new Date()
      const from = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 6)
      return { from: fmt(from), to: fmt(now) }
    },
  },
  {
    label: '최근 30일',
    range: () => {
      const now = new Date()
      const from = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 29)
      return { from: fmt(from), to: fmt(now) }
    },
  },
  {
    label: '최근 90일',
    range: () => {
      const now = new Date()
      const from = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 89)
      return { from: fmt(from), to: fmt(now) }
    },
  },
  {
    label: '이번 달',
    range: () => {
      const now = new Date()
      const from = new Date(now.getFullYear(), now.getMonth(), 1)
      const to = new Date(now.getFullYear(), now.getMonth() + 1, 0)
      return { from: fmt(from), to: fmt(to) }
    },
  },
  {
    label: '지난 달',
    range: () => {
      const now = new Date()
      const from = new Date(now.getFullYear(), now.getMonth() - 1, 1)
      const to = new Date(now.getFullYear(), now.getMonth(), 0)
      return { from: fmt(from), to: fmt(to) }
    },
  },
]

export function FilterBar({ value, onChange }: FilterBarProps) {
  const applyPreset = (preset: Preset) => {
    const { from, to } = preset.range()
    onChange({ ...value, from, to })
  }

  return (
    <div
      className="flex flex-col gap-3 px-5 py-3 rounded-xl"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: '1px solid var(--color-border)',
        boxShadow: 'var(--shadow-card)',
      }}
      role="search"
      aria-label="기간 및 프로젝트 필터"
    >
      <div className="flex flex-wrap items-center gap-3">
        <span className="text-xs font-medium" style={{ color: 'var(--color-text-secondary)' }}>
          기간
        </span>
        <input
          type="date"
          value={value.from}
          max={value.to}
          onChange={(e) => onChange({ ...value, from: e.target.value })}
          style={inputStyle}
          aria-label="시작 날짜"
        />
        <span className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>~</span>
        <input
          type="date"
          value={value.to}
          min={value.from}
          onChange={(e) => onChange({ ...value, to: e.target.value })}
          style={inputStyle}
          aria-label="종료 날짜"
        />

        <div
          className="h-4 w-px mx-1"
          style={{ backgroundColor: 'var(--color-border)' }}
          aria-hidden="true"
        />

        <span className="text-xs font-medium" style={{ color: 'var(--color-text-secondary)' }}>
          프로젝트
        </span>
        <input
          type="text"
          value={value.project}
          onChange={(e) => onChange({ ...value, project: e.target.value })}
          placeholder="전체"
          style={{ ...inputStyle, minWidth: 120 }}
          aria-label="프로젝트 태그 필터"
        />
      </div>

      <div
        role="group"
        aria-label="기간 프리셋"
        className="flex flex-wrap items-center gap-1.5"
      >
        {PRESETS.map((preset) => {
          const { from, to } = preset.range()
          const isActive = value.from === from && value.to === to
          return (
            <button
              key={preset.label}
              type="button"
              onClick={() => applyPreset(preset)}
              aria-pressed={isActive}
              className="text-xs rounded-md px-2.5 py-1 transition-colors"
              style={{
                cursor: 'pointer',
                backgroundColor: isActive ? 'var(--color-accent)' : 'transparent',
                color: isActive ? '#fff' : 'var(--color-text-secondary)',
                border: '1px solid var(--color-border)',
              }}
            >
              {preset.label}
            </button>
          )
        })}
      </div>
    </div>
  )
}
