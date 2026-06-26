// TokenLedger 대시보드 — 진입점 + 인증 게이트
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { Dashboard } from './pages/Dashboard'
import { AuthProvider, useAuth } from './auth/useAuth'
import { LoginScreen } from './auth/LoginScreen'

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: 1,
      retryDelay: 1000,
    },
  },
})

export default function App() {
  return (
    <AuthProvider>
      <QueryClientProvider client={queryClient}>
        <AppShell />
      </QueryClientProvider>
    </AuthProvider>
  )
}

/** 인증 상태에 따라 로그인 화면 또는 대시보드를 렌더한다. */
function AppShell() {
  const { isAuthenticated } = useAuth()

  if (!isAuthenticated) {
    return <LoginScreen />
  }

  return (
    <div className="min-h-screen" style={{ backgroundColor: 'var(--color-surface)' }}>
      <Header />
      <Dashboard />
    </div>
  )
}

function Header() {
  const { role, logout } = useAuth()

  return (
    <header
      className="border-b px-6 py-4 flex items-center justify-between sticky top-0 z-10"
      style={{
        backgroundColor: 'var(--color-surface-raised)',
        borderColor: 'var(--color-border)',
        boxShadow: '0 1px 0 oklch(0% 0 0 / 0.04)',
        backdropFilter: 'blur(8px)',
      }}
    >
      <div className="flex items-center gap-3">
        {/* 로고 마크 */}
        <div
          className="w-8 h-8 rounded-lg flex items-center justify-center text-white text-sm font-bold"
          style={{ backgroundColor: 'var(--color-accent)' }}
          aria-hidden="true"
        >
          TL
        </div>
        <span
          className="text-lg font-semibold tracking-tight"
          style={{ color: 'var(--color-text-primary)' }}
        >
          TokenLedger
        </span>
      </div>

      <div className="flex items-center gap-3">
        {/* 역할 배지 */}
        {role && (
          <span
            className="text-xs font-medium px-2 py-1 rounded-full"
            style={{
              backgroundColor: 'var(--color-accent-subtle)',
              color: 'var(--color-accent)',
            }}
            title={role === 'ADMIN' ? '예산 편집 가능' : '조회 전용'}
          >
            {role === 'ADMIN' ? '관리자' : '뷰어'}
          </span>
        )}

        {/* Swagger UI 링크 */}
        <a
          href="http://localhost:8080/swagger-ui"
          target="_blank"
          rel="noopener noreferrer"
          className="text-xs px-3 py-1.5 rounded-lg transition-colors"
          style={{
            color: 'var(--color-text-secondary)',
            border: '1px solid var(--color-border)',
            backgroundColor: 'transparent',
            textDecoration: 'none',
          }}
          onMouseEnter={(e) => {
            (e.currentTarget as HTMLAnchorElement).style.backgroundColor = 'var(--color-surface)'
          }}
          onMouseLeave={(e) => {
            (e.currentTarget as HTMLAnchorElement).style.backgroundColor = 'transparent'
          }}
        >
          API Docs
        </a>

        {/* 로그아웃 */}
        <button
          type="button"
          onClick={logout}
          className="text-xs px-3 py-1.5 rounded-lg transition-colors"
          style={{
            color: 'var(--color-text-secondary)',
            border: '1px solid var(--color-border)',
            backgroundColor: 'transparent',
            cursor: 'pointer',
          }}
          onMouseEnter={(e) => {
            (e.currentTarget as HTMLButtonElement).style.backgroundColor = 'var(--color-surface)'
          }}
          onMouseLeave={(e) => {
            (e.currentTarget as HTMLButtonElement).style.backgroundColor = 'transparent'
          }}
        >
          로그아웃
        </button>
      </div>
    </header>
  )
}
