import { createContext, useCallback, useContext, useEffect, useRef, useState, type ReactNode } from 'react'
import {
  loginWithPassword,
  logoutSession,
  refreshSession,
  type AuthTokenResponse,
  type RoleName,
  type UserSummary,
} from '../api/auth'
import { registerSessionInvalidatedHandler, setInMemoryAccessToken } from '../api/client'
import { Button, Modal } from '../components/ui'

interface AuthContextValue {
  user: UserSummary | null
  isAuthenticated: boolean
  isInitializing: boolean
  login: (email: string, password: string) => Promise<AuthTokenResponse>
  logout: () => Promise<void>
  hasRole: (role: RoleName) => boolean
}

const AuthContext = createContext<AuthContextValue | null>(null)

const IDLE_WARNING_MS = 5 * 60 * 1000
const IDLE_LOGOUT_MS = 10 * 60 * 1000

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserSummary | null>(null)
  const [isInitializing, setIsInitializing] = useState(true)
  const [idleWarningOpen, setIdleWarningOpen] = useState(false)

  const warnTimerRef = useRef<number | null>(null)
  const logoutTimerRef = useRef<number | null>(null)

  const clearAuth = useCallback(() => {
    setInMemoryAccessToken(null)
    setUser(null)
    setIdleWarningOpen(false)
  }, [])

  const logout = useCallback(async () => {
    try {
      await logoutSession()
    } catch {
      // Ignore network errors during logout cleanup.
    } finally {
      clearAuth()
    }
  }, [clearAuth])

  const login = useCallback(async (email: string, password: string) => {
    const result = await loginWithPassword({ email, password })
    setInMemoryAccessToken(result.accessToken)
    setUser(result.user)
    return result
  }, [])

  const hasRole = useCallback(
    (role: RoleName) => Boolean(user?.roles.includes(role)),
    [user],
  )

  useEffect(() => {
    registerSessionInvalidatedHandler(clearAuth)
  }, [clearAuth])

  // Attempt silent cookie-based session restoration on initial app load.
  useEffect(() => {
    let active = true
    refreshSession()
      .then((res) => {
        if (active) {
          setInMemoryAccessToken(res.accessToken)
          setUser(res.user)
        }
      })
      .catch(() => {
        if (active) {
          clearAuth()
        }
      })
      .finally(() => {
        if (active) {
          setIsInitializing(false)
        }
      })
    return () => {
      active = false
    }
  }, [clearAuth])

  // Idle session warning at 5 minutes and automatic sign-out at 10 minutes.
  const resetIdleTimers = useCallback(() => {
    if (warnTimerRef.current) window.clearTimeout(warnTimerRef.current)
    if (logoutTimerRef.current) window.clearTimeout(logoutTimerRef.current)
    if (!user) return

    setIdleWarningOpen(false)
    warnTimerRef.current = window.setTimeout(() => setIdleWarningOpen(true), IDLE_WARNING_MS)
    logoutTimerRef.current = window.setTimeout(() => {
      void logout()
    }, IDLE_LOGOUT_MS)
  }, [user, logout])

  useEffect(() => {
    if (!user) return
    resetIdleTimers()
    const events: Array<keyof WindowEventMap> = ['mousedown', 'keydown', 'scroll', 'touchstart']
    const handleActivity = () => resetIdleTimers()
    events.forEach((evt) => window.addEventListener(evt, handleActivity, { passive: true }))
    return () => {
      events.forEach((evt) => window.removeEventListener(evt, handleActivity))
      if (warnTimerRef.current) window.clearTimeout(warnTimerRef.current)
      if (logoutTimerRef.current) window.clearTimeout(logoutTimerRef.current)
    }
  }, [user, resetIdleTimers])

  return (
    <AuthContext.Provider
      value={{
        user,
        isAuthenticated: Boolean(user),
        isInitializing,
        login,
        logout,
        hasRole,
      }}
    >
      {children}
      <Modal
        open={idleWarningOpen}
        onOpenChange={setIdleWarningOpen}
        title="Session inactivity notice"
        description="For your account security, inactive sessions end automatically after 10 minutes."
        footer={
          <>
            <Button variant="secondary" onClick={() => void logout()}>
              Sign out now
            </Button>
            <Button variant="primary" onClick={resetIdleTimers}>
              Stay signed in
            </Button>
          </>
        }
      >
        <p className="text-sm text-ink-600">
          You have been inactive for 5 minutes. Select Stay signed in to continue your session.
        </p>
      </Modal>
    </AuthContext.Provider>
  )
}

export function useAuth() {
  const ctx = useContext(AuthContext)
  if (!ctx) {
    throw new Error('useAuth must be used within AuthProvider')
  }
  return ctx
}
