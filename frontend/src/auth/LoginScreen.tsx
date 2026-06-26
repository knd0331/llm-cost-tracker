// 로그인 화면 — JWT 인증. 모든 조회 API 가 인증을 요구하므로 진입 게이트 역할.
import { useState, type FormEvent, type CSSProperties } from 'react'
import { useAuth } from './useAuth'

// DataSeeder 가 시드하는 데모 계정 (로컬 데모/심사 편의)
// 관리자 = 쓰기 가능(ADMIN), 일반 = 조회 전용(VIEWER)
const DEMO_ACCOUNTS = [
  { label: '관리자', email: 'admin@tokenledger.local', password: 'adminpass123' },
  { label: '일반(뷰어)', email: 'viewer@tokenledger.local', password: 'viewerpass123' },
] as const

const fieldStyle: CSSProperties = {
  backgroundColor: 'var(--color-surface)',
  border: '1px solid var(--color-border)',
  color: 'var(--color-text-primary)',
  borderRadius: '0.625rem',
  padding: '0.625rem 0.875rem',
  fontSize: '0.9375rem',
  width: '100%',
  outline: 'none',
}

const labelStyle: CSSProperties = {
  fontSize: '0.75rem',
  fontWeight: 600,
  letterSpacing: '0.02em',
  textTransform: 'uppercase',
  color: 'var(--color-text-secondary)',
  display: 'block',
  marginBottom: '0.4rem',
}

export function LoginScreen() {
  const { login } = useAuth()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  async function handleSubmit(e: FormEvent) {
    e.preventDefault()
    setError(null)
    setSubmitting(true)
    try {
      await login(email, password)
    } catch (err) {
      setError(err instanceof Error ? err.message : '로그인에 실패했습니다.')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <main
      className="min-h-screen flex items-center justify-center px-4"
      style={{
        backgroundColor: 'var(--color-surface)',
        backgroundImage:
          'radial-gradient(120% 80% at 50% -10%, var(--color-accent-subtle), transparent 60%)',
      }}
    >
      <div className="w-full max-w-sm">
        {/* ── 브랜드 헤더 ─────────────────────────────── */}
        <div className="flex flex-col items-center mb-8 text-center">
          <div
            className="w-12 h-12 rounded-2xl flex items-center justify-center text-white text-base font-bold mb-4"
            style={{
              backgroundColor: 'var(--color-accent)',
              boxShadow: '0 8px 24px -8px var(--color-accent)',
            }}
            aria-hidden="true"
          >
            TL
          </div>
          <h1
            className="text-2xl font-bold tracking-tight"
            style={{ color: 'var(--color-text-primary)' }}
          >
            TokenLedger
          </h1>
          <p className="text-sm mt-1" style={{ color: 'var(--color-text-secondary)' }}>
            LLM 사용량·비용 대시보드에 로그인
          </p>
        </div>

        {/* ── 로그인 카드 ─────────────────────────────── */}
        <form
          onSubmit={handleSubmit}
          className="rounded-2xl p-7 flex flex-col gap-5"
          style={{
            backgroundColor: 'var(--color-surface-raised)',
            border: '1px solid var(--color-border)',
            boxShadow: 'var(--shadow-card)',
          }}
          aria-label="로그인 폼"
        >
          {error && (
            <div
              className="flex items-start gap-2 rounded-lg px-3 py-2.5 text-sm"
              style={{
                backgroundColor: 'oklch(98% 0.01 25)',
                border: '1px solid oklch(88% 0.04 25)',
                color: 'var(--color-danger)',
              }}
              role="alert"
            >
              {error}
            </div>
          )}

          <div>
            <label htmlFor="email" style={labelStyle}>
              이메일
            </label>
            <input
              id="email"
              type="email"
              autoComplete="username"
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="admin@tokenledger.local"
              style={fieldStyle}
            />
          </div>

          <div>
            <label htmlFor="password" style={labelStyle}>
              비밀번호
            </label>
            <input
              id="password"
              type="password"
              autoComplete="current-password"
              required
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder="••••••••"
              style={fieldStyle}
            />
          </div>

          <button
            type="submit"
            disabled={submitting}
            className="rounded-lg py-2.5 font-semibold text-sm transition-opacity"
            style={{
              backgroundColor: 'var(--color-accent)',
              color: 'white',
              border: 'none',
              cursor: submitting ? 'not-allowed' : 'pointer',
              opacity: submitting ? 0.7 : 1,
            }}
          >
            {submitting ? '로그인 중…' : '로그인'}
          </button>

          {/* ── 데모 계정 채우기 (심사 편의) ──────────── */}
          <div className="flex flex-col items-center gap-2">
            <span className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
              데모 계정 채우기
            </span>
            <div className="flex gap-2">
              {DEMO_ACCOUNTS.map((acc) => (
                <button
                  key={acc.email}
                  type="button"
                  onClick={() => {
                    setEmail(acc.email)
                    setPassword(acc.password)
                    setError(null)
                  }}
                  className="text-xs px-3 py-1.5 rounded-lg transition-opacity hover:opacity-80"
                  style={{
                    color: 'var(--color-accent)',
                    background: 'transparent',
                    border: '1px solid var(--color-border)',
                    cursor: 'pointer',
                  }}
                >
                  {acc.label}
                </button>
              ))}
            </div>
          </div>
        </form>
      </div>
    </main>
  )
}
