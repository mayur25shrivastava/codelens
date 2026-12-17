import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import App from '../App'
import { authFetch, getAccessToken, onSessionLost, setAccessToken } from '../api/auth'
import { AuthProvider } from '../auth/AuthContext'

const json = (body: unknown, status = 200, headers: Record<string, string> = {}) =>
  new Response(status === 204 ? null : JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', ...headers },
  })

const user = { id: 'u1', email: 'me@example.com', role: 'USER' }
const session = (token = 't1') => ({ user, accessToken: token, expiresInSeconds: 900 })
const error = (status: number, code: string, message: string, headers: Record<string, string> = {}) =>
  json({ status, code, message }, status, headers)

type Handler = (url: string, init?: RequestInit) => Response | Promise<Response>

/** Replaces fetch with a router: first matching "METHOD path" handler wins; unknown API calls are empty lists/ok. */
function mockApi(routes: Record<string, Handler>) {
  const calls: Array<{ url: string; init?: RequestInit }> = []
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      calls.push({ url, init })
      const key = `${init?.method ?? 'GET'} ${url.split('?')[0]}`
      const handler = routes[key]
      if (handler) return handler(url, init)
      if (url === '/api/health') return json({ status: 'UP', version: '1', db: 'UP' })
      if (url.startsWith('/api/repos')) return json([])
      return error(404, 'NOT_FOUND', 'nope')
    }),
  )
  return calls
}

const bearer = (init?: RequestInit) => (init?.headers as Record<string, string> | undefined)?.Authorization

function renderApp(route = '/') {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={qc}>
      <AuthProvider>
        <MemoryRouter initialEntries={[route]}>
          <App />
        </MemoryRouter>
      </AuthProvider>
    </QueryClientProvider>,
  )
}

beforeEach(() => setAccessToken(null))
afterEach(() => {
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

describe('authFetch', () => {
  it('sends no Authorization header without a token and a Bearer header with one', async () => {
    const calls = mockApi({ 'GET /api/x': () => json({}) })
    await authFetch('/api/x')
    expect(bearer(calls[0].init)).toBeUndefined()
    setAccessToken('abc')
    await authFetch('/api/x')
    expect(bearer(calls[1].init)).toBe('Bearer abc')
  })

  it('renews the token once on 401 and retries with the new one', async () => {
    setAccessToken('old')
    let first = true
    const calls = mockApi({
      'GET /api/x': (_u, init) => {
        if (first) {
          first = false
          return error(401, 'UNAUTHENTICATED', 'Sign in')
        }
        return bearer(init) === 'Bearer new' ? json({ ok: true }) : error(401, 'UNAUTHENTICATED', 'Sign in')
      },
      'POST /api/auth/refresh': () => json(session('new')),
    })
    const res = await authFetch('/api/x')
    expect(res.status).toBe(200)
    expect(getAccessToken()).toBe('new')
    expect(calls.filter((c) => c.url === '/api/auth/refresh')).toHaveLength(1)
  })

  it('shares one refresh between parallel requests (the refresh cookie works only once)', async () => {
    setAccessToken('old')
    const calls = mockApi({
      'GET /api/x': (_u, init) => (bearer(init) === 'Bearer new' ? json({}) : error(401, 'UNAUTHENTICATED', 'Sign in')),
      'POST /api/auth/refresh': async () => {
        await new Promise((r) => setTimeout(r, 10))
        return json(session('new'))
      },
    })
    const results = await Promise.all([authFetch('/api/x'), authFetch('/api/x'), authFetch('/api/x')])
    expect(results.map((r) => r.status)).toEqual([200, 200, 200])
    expect(calls.filter((c) => c.url === '/api/auth/refresh')).toHaveLength(1)
  })

  it('drops the token and tells listeners when the session cannot be renewed', async () => {
    setAccessToken('old')
    mockApi({
      'GET /api/x': () => error(401, 'UNAUTHENTICATED', 'Sign in'),
      'POST /api/auth/refresh': () => error(401, 'INVALID_REFRESH', 'expired'),
    })
    const lost = vi.fn()
    const off = onSessionLost(lost)
    const res = await authFetch('/api/x')
    off()
    expect(res.status).toBe(401)
    expect(getAccessToken()).toBeNull()
    expect(lost).toHaveBeenCalledTimes(1)
  })
})

describe('login flow', () => {
  it('sends a signed-out visitor to the login page', async () => {
    mockApi({
      'GET /api/auth/me': () => error(401, 'UNAUTHENTICATED', 'Sign in'),
      'POST /api/auth/refresh': () => error(401, 'INVALID_REFRESH', 'expired'),
    })
    renderApp('/')
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })

  it('logs in, keeps the token only in memory and lands on the home page', async () => {
    let signedIn = false
    mockApi({
      'GET /api/auth/me': (_u, init) =>
        signedIn && bearer(init) === 'Bearer t1'
          ? json({ ...user, authMode: 'jwt' })
          : error(401, 'UNAUTHENTICATED', 'Sign in'),
      'POST /api/auth/refresh': () => error(401, 'INVALID_REFRESH', 'expired'),
      'POST /api/auth/login': (_u, init) => {
        expect(JSON.parse(String(init?.body))).toEqual({ email: 'me@example.com', password: 'a long password' })
        signedIn = true
        return json(session('t1'))
      },
    })
    renderApp('/')
    await userEvent.type(await screen.findByLabelText('Email'), 'me@example.com')
    await userEvent.type(screen.getByLabelText('Password'), 'a long password')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByText('Your repositories')).toBeInTheDocument()
    expect(screen.getByText('me@example.com')).toBeInTheDocument()
    expect(getAccessToken()).toBe('t1')
    expect(JSON.stringify(localStorage)).not.toContain('t1')
    expect(JSON.stringify(sessionStorage)).not.toContain('t1')
  })

  it('shows the server message and the retry delay when sign-in fails', async () => {
    mockApi({
      'GET /api/auth/me': () => error(401, 'UNAUTHENTICATED', 'Sign in'),
      'POST /api/auth/refresh': () => error(401, 'INVALID_REFRESH', 'expired'),
      'POST /api/auth/login': () => error(429, 'RATE_LIMITED', 'Too many requests.', { 'Retry-After': '42' }),
    })
    renderApp('/login')
    await userEvent.type(await screen.findByLabelText('Email'), 'me@example.com')
    await userEvent.type(screen.getByLabelText('Password'), 'whatever password')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Too many requests. (try again in 42s)')
  })

  it('registers a new account', async () => {
    let signedIn = false
    mockApi({
      'GET /api/auth/me': () => (signedIn ? json({ ...user, authMode: 'jwt' }) : error(401, 'UNAUTHENTICATED', 'Sign in')),
      'POST /api/auth/refresh': () => error(401, 'INVALID_REFRESH', 'expired'),
      'POST /api/auth/register': () => {
        signedIn = true
        return json(session('t2'), 201)
      },
    })
    renderApp('/login')
    await userEvent.click(await screen.findByRole('button', { name: 'No account? Create one' }))
    await userEvent.type(screen.getByLabelText('Email'), 'me@example.com')
    await userEvent.type(screen.getByLabelText(/^Password/), 'a long password')
    await userEvent.click(screen.getByRole('button', { name: 'Create account' }))
    expect(await screen.findByText('Your repositories')).toBeInTheDocument()
  })

  it('signs out and returns to the login page', async () => {
    setAccessToken('t1')
    const calls = mockApi({
      'GET /api/auth/me': () => json({ ...user, authMode: 'jwt' }),
      'POST /api/auth/logout': () => new Response(null, { status: 204 }),
    })
    renderApp('/')
    await userEvent.click(await screen.findByRole('button', { name: 'Sign out' }))
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
    expect(calls.some((c) => c.url === '/api/auth/logout')).toBe(true)
    expect(getAccessToken()).toBeNull()
  })

  it('in dev mode (no login on the server) there is nothing to sign out of', async () => {
    mockApi({ 'GET /api/auth/me': () => json({ ...user, email: 'dev@codelens.local', authMode: 'dev' }) })
    renderApp('/')
    expect(await screen.findByText('Your repositories')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Sign out' })).not.toBeInTheDocument()
  })
})

describe('usage page', () => {
  it('shows today against the limits and the daily history', async () => {
    mockApi({
      'GET /api/auth/me': () => json({ ...user, authMode: 'jwt' }),
      'GET /api/usage': () =>
        json({
          limits: { maxQuestionsPerDay: 200, maxTokensPerDay: 300000, maxReposPerUser: 10 },
          today: { day: '2026-12-06', questions: 3, inputTokens: 1000, outputTokens: 500, costUsd: 0.0105 },
          repoCount: 2,
          daily: [
            { day: '2026-12-06', questions: 3, inputTokens: 1000, outputTokens: 500, costUsd: 0.0105 },
            { day: '2026-12-05', questions: 1, inputTokens: 10, outputTokens: 5, costUsd: 0 },
          ],
        }),
    })
    renderApp('/usage')
    expect(await screen.findByText('3 / 200')).toBeInTheDocument()
    expect(screen.getByText('1,500 / 300,000')).toBeInTheDocument()
    expect(screen.getByText('2 / 10')).toBeInTheDocument()
    expect(screen.getByText('$0.0105')).toBeInTheDocument()
    expect(screen.getByText('—')).toBeInTheDocument()
    await waitFor(() => expect(screen.getAllByRole('progressbar')).toHaveLength(3))
  })
})
