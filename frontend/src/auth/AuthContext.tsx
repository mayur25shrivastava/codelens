import { useQueryClient } from '@tanstack/react-query'
import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import * as authApi from '../api/auth'
import type { Me } from '../api/auth'

type Status = 'loading' | 'authed' | 'anon'

interface AuthState {
  status: Status
  user: Me | null
  /** "dev" means the server has no login at all (single local user), so there is nothing to sign out of. */
  login: (email: string, password: string) => Promise<void>
  register: (email: string, password: string) => Promise<void>
  logout: () => Promise<void>
}

const AuthContext = createContext<AuthState | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient()
  const [status, setStatus] = useState<Status>('loading')
  const [user, setUser] = useState<Me | null>(null)

  const loadMe = useCallback(async () => {
    try {
      setUser(await authApi.getMe())
      setStatus('authed')
    } catch {
      setUser(null)
      setStatus('anon')
    }
  }, [])

  useEffect(() => {
    void loadMe()
  }, [loadMe])

  useEffect(
    () =>
      authApi.onSessionLost(() => {
        queryClient.clear() // never show one user's cached data to the next person at this browser
        setUser(null)
        setStatus('anon')
      }),
    [queryClient],
  )

  const value = useMemo<AuthState>(
    () => ({
      status,
      user,
      login: async (email, password) => {
        await authApi.login(email, password)
        queryClient.clear()
        await loadMe()
      },
      register: async (email, password) => {
        await authApi.register(email, password)
        queryClient.clear()
        await loadMe()
      },
      logout: async () => {
        await authApi.logout()
        queryClient.clear()
        setUser(null)
        setStatus('anon')
      },
    }),
    [status, user, queryClient, loadMe],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth(): AuthState {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth must be used inside <AuthProvider>')
  return ctx
}
