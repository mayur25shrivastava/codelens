import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Job, Repo } from '../api/client'
import IndexProgress from '../components/IndexProgress'
import RepoList from '../components/RepoList'
import SubmitRepoForm from '../components/SubmitRepoForm'
import RepoPage from '../pages/RepoPage'
import { sseResponse } from './helpers'

function wrap(ui: React.ReactNode, route = '/') {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const spy = vi.spyOn(qc, 'invalidateQueries')
  const view = render(
    <QueryClientProvider client={qc}>
      <MemoryRouter initialEntries={[route]}>
        <Routes>
          <Route path="/" element={ui} />
          <Route path="/repos/:id" element={ui} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
  return { ...view, invalidated: spy }
}

const repo = (over: Partial<Repo> = {}): Repo => ({
  id: 'r1', url: 'https://github.com/o/n', owner: 'o', name: 'n', defaultBranch: 'main', status: 'READY',
  lastIndexedCommitSha: 'abcdef123', fileCount: 2, chunkCount: 3, errorMessage: null, createdAt: 'x', ...over,
})

const job = (over: Partial<Job> = {}): Job => ({
  jobId: 'j1', status: 'SUCCEEDED', stage: null, progressPct: 100, mode: 'FULL', attempt: 1, filesDone: 2, filesTotal: 2,
  filesUnchanged: 0, filesRemoved: 0, error: null, ...over,
})

const progressEvents = (): Array<[string, unknown]> => [
  ['progress', { status: 'RUNNING', stage: 'EMBEDDING', progressPct: 52, filesDone: 5, filesTotal: 10, mode: 'INCREMENTAL' }],
]

afterEach(() => vi.restoreAllMocks())

describe('IndexProgress', () => {
  it('shows stage, file counts and a progress bar from the stream', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => sseResponse(progressEvents()))
    wrap(<IndexProgress repoId="r1" />)
    expect(await screen.findByText(/Embedding files \(5\/10 files\)/)).toBeInTheDocument()
    expect(screen.getByText(/updating changed files only/)).toBeInTheDocument()
    expect(screen.getByRole('progressbar')).toHaveAttribute('aria-valuenow', '52')
  })

  it('refreshes repos, status and tree when the job is done', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () =>
      sseResponse([...progressEvents(), ['done', { status: 'READY', fileCount: 2, chunkCount: 3 }]]),
    )
    const { invalidated } = wrap(<IndexProgress repoId="r1" />)
    await waitFor(() => expect(invalidated).toHaveBeenCalledWith({ queryKey: ['repos'] }))
    expect(invalidated).toHaveBeenCalledWith({ queryKey: ['status', 'r1'] })
    expect(invalidated).toHaveBeenCalledWith({ queryKey: ['tree', 'r1'] })
  })

  it('opens the status stream with Accept: text/event-stream', async () => {
    let accept = ''
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (_u, init) => {
      accept = new Headers(init?.headers).get('Accept') ?? ''
      return sseResponse(progressEvents())
    })
    wrap(<IndexProgress repoId="r1" />)
    await screen.findByRole('progressbar')
    await waitFor(() => expect(accept).toBe('text/event-stream'))
  })
})

describe('RepoList', () => {
  it('shows live progress for an indexing repo and no link until it is ready', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input)
      if (url === '/api/repos') return new Response(JSON.stringify([repo({ status: 'INDEXING' })]))
      return sseResponse(progressEvents())
    })
    wrap(<RepoList />)
    expect(await screen.findByRole('progressbar')).toBeInTheDocument()
    expect(screen.queryByRole('link')).not.toBeInTheDocument()
  })
})

describe('SubmitRepoForm', () => {
  it('returns right away with a queued message', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(JSON.stringify({ repo: repo({ status: 'PENDING' }), job: job({ status: 'QUEUED', progressPct: 0 }) }), { status: 202 }),
    )
    wrap(<SubmitRepoForm />)
    await userEvent.type(screen.getByLabelText(/GitHub repository URL/), 'https://github.com/o/n')
    await userEvent.click(screen.getByRole('button', { name: 'Index repository' }))
    expect(await screen.findByText(/Queued\./)).toBeInTheDocument()
  })
})

describe('RepoPage indexing controls', () => {
  function backend(onReindex: (body: unknown) => void, repoOver: Partial<Repo> = {}, jobOver: Partial<Job> | null = {}) {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = String(input)
      if (url === '/api/repos/r1') return new Response(JSON.stringify(repo(repoOver)))
      if (url === '/api/repos/r1/status')
        return new Response(JSON.stringify({ status: repoOver.status ?? 'READY', errorMessage: repoOver.errorMessage ?? null, job: jobOver === null ? null : job(jobOver) }))
      if (url === '/api/repos/r1/reindex') {
        onReindex(JSON.parse(String(init?.body)))
        return new Response(JSON.stringify({ repo: repo(), job: job({ status: 'QUEUED', progressPct: 0 }) }), { status: 202 })
      }
      if (url === '/api/repos/r1/status/stream') return sseResponse(progressEvents())
      if (url === '/api/repos/r1/conversations') return new Response('[]')
      if (url === '/api/repos/r1/tree') return new Response(JSON.stringify({ name: '', path: '', type: 'dir', children: [] }))
      return new Response('{}', { status: 404 })
    })
  }

  it('Update index starts an incremental (non-forced) re-index', async () => {
    const bodies: unknown[] = []
    backend((b) => bodies.push(b))
    wrap(<RepoPage />, '/repos/r1')
    await userEvent.click(await screen.findByRole('button', { name: 'Update index' }))
    await waitFor(() => expect(bodies).toEqual([{ force: false }]))
  })

  it('Rebuild from scratch asks for confirmation and sends force: true', async () => {
    const bodies: unknown[] = []
    backend((b) => bodies.push(b))
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true)
    wrap(<RepoPage />, '/repos/r1')
    await userEvent.click(await screen.findByRole('button', { name: 'Rebuild from scratch' }))
    expect(confirm).toHaveBeenCalled()
    await waitFor(() => expect(bodies).toEqual([{ force: true }]))
  })

  it('does not rebuild when the confirmation is declined', async () => {
    const bodies: unknown[] = []
    backend((b) => bodies.push(b))
    vi.spyOn(window, 'confirm').mockReturnValue(false)
    wrap(<RepoPage />, '/repos/r1')
    await userEvent.click(await screen.findByRole('button', { name: 'Rebuild from scratch' }))
    expect(bodies).toEqual([])
  })

  it('shows progress instead of buttons while a job is running, even for a READY repo', async () => {
    backend(() => undefined, {}, { status: 'RUNNING', stage: 'EMBEDDING', progressPct: 30 })
    wrap(<RepoPage />, '/repos/r1')
    expect(await screen.findByRole('progressbar')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Update index' })).not.toBeInTheDocument()
  })

  it('shows the error of a failed re-index while keeping the repo usable', async () => {
    backend(() => undefined, { errorMessage: 'Re-index failed: Indexing failed unexpectedly.' })
    wrap(<RepoPage />, '/repos/r1')
    expect(await screen.findByText(/Re-index failed/)).toBeInTheDocument()
    expect(await screen.findByText(/Ask a question about this repository/)).toBeInTheDocument()
  })

  it('shows a failed repo with its error and a way to retry', async () => {
    backend(() => undefined, { status: 'FAILED', errorMessage: 'Repository is too large.' }, { status: 'FAILED', error: 'Repository is too large.' })
    wrap(<RepoPage />, '/repos/r1')
    expect(await screen.findByText('Repository is too large.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Update index' })).toBeInTheDocument()
  })
})
