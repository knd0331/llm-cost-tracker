// 빈 상태 / 오류 상태 컴포넌트

interface EmptyStateProps {
  icon?: React.ReactNode
  title: string
  description?: string
}

export function EmptyState({ icon, title, description }: EmptyStateProps) {
  return (
    <div
      className="flex flex-col items-center justify-center py-12 px-6 text-center rounded-xl"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        border: '1px dashed var(--color-border)',
      }}
    >
      {icon && (
        <div
          className="w-12 h-12 rounded-xl flex items-center justify-center mb-4"
          style={{ backgroundColor: 'var(--color-accent-subtle)' }}
        >
          {icon}
        </div>
      )}
      <p className="text-sm font-medium" style={{ color: 'var(--color-text-primary)' }}>
        {title}
      </p>
      {description && (
        <p className="text-xs mt-1" style={{ color: 'var(--color-text-secondary)' }}>
          {description}
        </p>
      )}
    </div>
  )
}

interface ErrorStateProps {
  message?: string
}

export function ErrorState({ message }: ErrorStateProps) {
  return (
    <div
      className="flex items-center gap-3 rounded-xl px-5 py-4"
      style={{
        backgroundColor: 'oklch(98% 0.01 25)',
        border: '1px solid oklch(88% 0.04 25)',
      }}
      role="alert"
    >
      <svg width="16" height="16" viewBox="0 0 24 24" fill="none"
        stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"
        style={{ color: 'var(--color-danger)', flexShrink: 0 }}>
        <circle cx="12" cy="12" r="10" />
        <line x1="12" y1="8" x2="12" y2="12" />
        <line x1="12" y1="16" x2="12.01" y2="16" />
      </svg>
      <span className="text-sm" style={{ color: 'var(--color-danger)' }}>
        {message ?? '데이터를 불러오지 못했습니다.'}
      </span>
    </div>
  )
}
