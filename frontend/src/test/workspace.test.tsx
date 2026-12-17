import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { TreeNode } from '../api/client'
import CodeViewer, { splitLines } from '../components/CodeViewer'
import FileTree from '../components/FileTree'
import RepoPage from '../pages/RepoPage'
import { assistant, citation } from './helpers'

const tree: TreeNode = {
  name: '',
  path: '',
  type: 'dir',
  children: [
    {
      name: 'src',
      path: 'src',
      type: 'dir',
      children: [
        { name: 'App.java', path: 'src/App.java', type: 'file', size: 10, language: 'java' },
      ],
    },
    { name: 'README.md', path: 'README.md', type: 'file', size: 5, language: 'markdown' },
  ],
}

function wrap(ui: React.ReactNode, route = '/repos/r1') {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={qc}>
      <MemoryRouter initialEntries={[route]}>
        <Routes>
          <Route path="/repos/:id" element={ui} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('FileTree', () => {
  it('expands directories and opens files', async () => {
    const onOpen = vi.fn()
    render(<FileTree root={tree} selectedPath={null} onOpen={onOpen} />)
    expect(screen.queryByText('App.java')).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /src/ }))
    await userEvent.click(screen.getByText('App.java'))
    expect(onOpen).toHaveBeenCalledWith('src/App.java')
  })

  it('auto-expands the folders of the selected file', () => {
    render(<FileTree root={tree} selectedPath="src/App.java" onOpen={() => undefined} />)
    expect(screen.getByText('App.java')).toBeInTheDocument()
    expect(screen.getByText('App.java')).toHaveAttribute('aria-current', 'true')
  })
})

describe('CodeViewer', () => {
  afterEach(() => vi.restoreAllMocks())

  it('splits lines like the server counts them', () => {
    expect(splitLines('a\nb\n')).toEqual(['a', 'b'])
    expect(splitLines('a\r\nb')).toEqual(['a', 'b'])
    expect(splitLines('')).toEqual([])
  })

  it('highlights exactly the cited line range', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(JSON.stringify({ path: 'src/App.java', language: 'java', sizeBytes: 30, lineCount: 5, content: 'l1\nl2\nl3\nl4\nl5\n' }), { status: 200 }),
    )
    wrap(<CodeViewer repoId="r1" target={{ path: 'src/App.java', startLine: 2, endLine: 4, nonce: 1 }} onClose={() => undefined} />)
    await screen.findByText('l3')
    const highlighted = Array.from(document.querySelectorAll('[data-highlighted="true"]')).map((e) => e.getAttribute('data-line'))
    expect(highlighted).toEqual(['2', '3', '4'])
    expect(screen.getByText('Lines 2-4')).toBeInTheDocument()
  })

  it('shows a message when the file is not indexed', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify({ code: 'NOT_FOUND', message: 'nope' }), { status: 404 }))
    wrap(<CodeViewer repoId="r1" target={{ path: 'gone.txt', nonce: 1 }} onClose={() => undefined} />)
    expect(await screen.findByRole('alert')).toHaveTextContent('not in the index')
  })
})

describe('RepoPage workspace', () => {
  const deletedFlag = { current: false }
  afterEach(() => {
    vi.restoreAllMocks()
    deletedFlag.current = false
  })

  function backend(extra: (url: string) => Response | undefined = () => undefined) {
    const repo = { id: 'r1', url: 'https://github.com/o/n', owner: 'o', name: 'n', defaultBranch: 'main', status: 'READY', lastIndexedCommitSha: 'abcdef123', fileCount: 2, chunkCount: 3, errorMessage: null, createdAt: 'x' }
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = String(input)
      const custom = extra(url)
      if (custom) return custom
      if (url === '/api/repos/r1') return new Response(JSON.stringify(repo))
      if (url === '/api/repos/r1/conversations') {
        return new Response(JSON.stringify([{ id: 'conv-9', repoId: 'r1', title: 'Where is main?', createdAt: 'x' }]))
      }
      if (url === '/api/conversations/conv-9') {
        return new Response(JSON.stringify({ id: 'conv-9', repoId: 'r1', title: 'Where is main?', messages: [
          { ...assistant({ id: 'u', role: 'user', content: 'Where is main?', citations: [], grounded: null }) },
          assistant({ content: 'In App.main [1].' }),
        ] }))
      }
      if (url === '/api/repos/r1/tree') return new Response(JSON.stringify(tree))
      if (url.startsWith('/api/repos/r1/files')) {
        return new Response(JSON.stringify({ path: citation.path, language: 'java', sizeBytes: 1, lineCount: 30, content: Array.from({ length: 30 }, (_, i) => `line ${i + 1}`).join('\n') }))
      }
      return new Response('{}', { status: 404 })
    })
  }

  it('restores the conversation from ?c= after a refresh and opens the viewer at the cited lines', async () => {
    backend()
    wrap(<RepoPage />, '/repos/r1?c=conv-9')
    expect(await screen.findByText(/In App\.main/)).toBeInTheDocument()
    expect(screen.getByText('Where is main?', { selector: 'p' })).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Open source 1' }))
    await screen.findByText('line 12')
    const lines = Array.from(document.querySelectorAll('[data-highlighted="true"]')).map((e) => Number(e.getAttribute('data-line')))
    expect(lines[0]).toBe(10)
    expect(lines[lines.length - 1]).toBe(24)
  })

  it('lists history, starts a new chat, and switches back', async () => {
    backend()
    wrap(<RepoPage />)
    const history = await screen.findByRole('list', { name: 'Conversations' })
    expect(await within(history).findByText('Where is main?')).toBeInTheDocument()
    await userEvent.click(within(history).getByText('Where is main?'))
    expect(await screen.findByText(/In App\.main/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'New chat' }))
    await waitFor(() => expect(screen.queryByText(/In App\.main/)).not.toBeInTheDocument())
    expect(screen.getByText(/Ask a question about this repository/)).toBeInTheDocument()
  })

  it('deleting the open conversation clears the chat', async () => {
    const deleted: string[] = []
    backend((url) => {
      if (url === '/api/conversations/conv-9' && deletedFlag.current) return new Response(null, { status: 404 })
      return undefined
    })
    const base = vi.mocked(globalThis.fetch).getMockImplementation()!
    vi.mocked(globalThis.fetch).mockImplementation(async (input, init) => {
      if (init?.method === 'DELETE') {
        deleted.push(String(input))
        deletedFlag.current = true
        return new Response(null, { status: 204 })
      }
      return base(input, init)
    })
    wrap(<RepoPage />, '/repos/r1?c=conv-9')
    await screen.findByText(/In App\.main/)
    await userEvent.click(screen.getByRole('button', { name: /Delete conversation/ }))
    await waitFor(() => expect(screen.queryByText(/In App\.main/)).not.toBeInTheDocument())
    expect(deleted).toEqual(['/api/conversations/conv-9'])
  })

  it('browses the file tree and opens a file in the viewer', async () => {
    backend()
    wrap(<RepoPage />)
    await userEvent.click(await screen.findByRole('tab', { name: 'Files' }))
    await userEvent.click(await screen.findByText('README.md'))
    expect(await screen.findByText('line 1')).toBeInTheDocument()
  })
})
