import { errorFrom } from './errors'

export interface AuthUser {
  id: string
  email: string
  role: string
}

export interface Me extends AuthUser {
  authMode: 'jwt' | 'dev'
}

interface AuthResponse {
  user: AuthUser
  accessToken: string
  expiresInSeconds: number
}

/**
 * The access token lives only in memory (never localStorage), so a script injected into the page cannot read a
 * long-lived credential. After a reload the HttpOnly refresh cookie is exchanged for a new access token.
 */
let accessToken: string | null = null
let refreshing: Promise<boolean> | null = null
const lostListeners = new Set<() => void>()

export const getAccessToken = () => accessToken
export const setAccessToken = (token: string | null) => {
  accessToken = token
}

/** Called when the session can no longer be renewed (refresh refused). */
export function onSessionLost(listener: () => void): () => void {
  lostListeners.add(listener)
  return () => lostListeners.delete(listener)
}

/** One refresh at a time: parallel requests that all got 401 share a single call (the cookie token works once). */
export function refreshSession(): Promise<boolean> {
  if (!refreshing) {
    refreshing = (async () => {
      try {
        const res = await fetch('/api/auth/refresh', { method: 'POST', headers: { Accept: 'application/json' } })
        if (!res.ok) return false
        accessToken = ((await res.json()) as AuthResponse).accessToken
        return true
      } catch {
        return false
      } finally {
        refreshing = null
      }
    })()
  }
  return refreshing
}

/** fetch() that sends the access token and, on 401, renews it once and retries. */
export async function authFetch(input: string, init: RequestInit = {}): Promise<Response> {
  const send = () =>
    fetch(
      input,
      accessToken
        ? { ...init, headers: { ...(init.headers as Record<string, string> | undefined), Authorization: `Bearer ${accessToken}` } }
        : init,
    )
  let res = await send()
  if (res.status === 401 && !input.startsWith('/api/auth/')) {
    if (await refreshSession()) res = await send()
    if (res.status === 401) {
      accessToken = null
      lostListeners.forEach((l) => l())
    }
  }
  return res
}

async function post(path: string, body?: unknown): Promise<Response> {
  return fetch(`/api/auth/${path}`, {
    method: 'POST',
    headers: { Accept: 'application/json', ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}) },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  })
}

async function sessionFrom(res: Response): Promise<AuthUser> {
  if (!res.ok) throw await errorFrom(res)
  const body = (await res.json()) as AuthResponse
  accessToken = body.accessToken
  return body.user
}

export const login = async (email: string, password: string) => sessionFrom(await post('login', { email, password }))
export const register = async (email: string, password: string) =>
  sessionFrom(await post('register', { email, password }))

export async function logout(): Promise<void> {
  try {
    await post('logout')
  } finally {
    accessToken = null
  }
}

/** Who am I. In dev mode the server answers without a token; in jwt mode this renews the session via the cookie. */
export async function getMe(): Promise<Me> {
  const res = await authFetch('/api/auth/me', { headers: { Accept: 'application/json' } })
  if (!res.ok) throw await errorFrom(res)
  return (await res.json()) as Me
}
