// 인증 컨텍스트 — JWT 토큰/역할 상태와 로그인·로그아웃을 제공한다.
import {
  createContext,
  useContext,
  useEffect,
  useState,
  useCallback,
  type ReactNode,
} from 'react'
import {
  authApi,
  getToken,
  getRole,
  setAuth,
  clearAuth,
  UNAUTHORIZED_EVENT,
} from '../api/client'
import type { UserRole } from '../api/types'

interface AuthState {
  token: string | null
  role: UserRole | null
  isAuthenticated: boolean
  isAdmin: boolean
  login: (email: string, password: string) => Promise<void>
  logout: () => void
}

const AuthContext = createContext<AuthState | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [token, setTokenState] = useState<string | null>(() => getToken())
  const [role, setRoleState] = useState<UserRole | null>(() => getRole())

  const login = useCallback(async (email: string, password: string) => {
    const res = await authApi.login({ email, password })
    setAuth(res.token, res.role)
    setTokenState(res.token)
    setRoleState(res.role)
  }, [])

  const logout = useCallback(() => {
    clearAuth()
    setTokenState(null)
    setRoleState(null)
  }, [])

  // 401 전역 신호(토큰 만료) → 상태 초기화하여 로그인 화면으로 복귀
  useEffect(() => {
    const handler = () => {
      setTokenState(null)
      setRoleState(null)
    }
    window.addEventListener(UNAUTHORIZED_EVENT, handler)
    return () => window.removeEventListener(UNAUTHORIZED_EVENT, handler)
  }, [])

  const value: AuthState = {
    token,
    role,
    isAuthenticated: !!token,
    isAdmin: role === 'ADMIN',
    login,
    logout,
  }

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth(): AuthState {
  const ctx = useContext(AuthContext)
  if (!ctx) {
    throw new Error('useAuth 는 AuthProvider 내부에서만 사용할 수 있습니다.')
  }
  return ctx
}
