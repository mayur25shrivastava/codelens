import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Citation } from '../api/client'
import ChatPanel from '../components/ChatPanel'
import CitationChip from '../components/CitationChip'
import MessageBubble from '../components/MessageBubble'
import { assistant, citation, openEndedSse, sseResponse } from './helpers'

const doneEvent = { messageId: 'm-final', usage: { inputTokens: 1, outputTokens: 2, model: 'fake' }, latencyMs: 5, grounded: true, status: 'COMPLETE' }

function streamEvents(): Array<[string, unknown]> {
  return [
    ['start', { conversationId: 'conv-1', userMessageId: 'u1' }],
    ['token', { text: 'Startup ' }],
    ['token', { text: 'happens in `App.main` ' }],
    ['token', { text: '[1] and [9].' }],
    ['citations', { citations: [citation], dropped: 1, text: 'Startup happens in `App.main` [1] and .' }],
    ['done', doneEvent],
  ]
}

function mockBackend(onMessages: (init?: RequestInit) => Response) {
  const calls: string[] = []
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
    const url = String(input)
    calls.push(url)
    if (url.endsWith('/conversations')) {
      return new Response(JSON.stringify({ id: 'conv-1', repoId: 'r1', title: null, createdAt: 'x' }), { status: 201 })
    }
    return onMessages(init)
  })
  return calls
}

const panel = (extra: Partial<React.ComponentProps<typeof ChatPanel>> = {}) => (
  <ChatPanel repoId="r1" conversationId={null} initialMessages={[]} {...extra} />
)

describe('CitationChip', () => {
  it('shows index, path and line range and reports clicks', async () => {
    const onOpen = vi.fn()
    render(<CitationChip citation={citation} onOpen={onOpen} />)
    expect(screen.getByText('[1]')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button'))
    expect(screen.getByText('src/main/java/App.java:10-24')).toBeInTheDocument()
    expect(onOpen).toHaveBeenCalledWith(citation)
  })

  it('collapses a single-line range', () => {
    render(<CitationChip citation={{ ...citation, startLine: 7, endLine: 7 }} />)
    expect(screen.getByText('src/main/java/App.java:7')).toBeInTheDocument()
  })
})

describe('MessageBubble', () => {
  it('renders markdown, and clicking an inline [n] opens that citation', async () => {
    const onOpen = vi.fn<(c: Citation) => void>()
    render(<MessageBubble message={assistant({ content: 'Uses **bold** and `code` here [1].' })} onOpenCitation={onOpen} />)
    expect(screen.getByText('bold').tagName).toBe('STRONG')
    expect(screen.getByText('code').tagName).toBe('CODE')
    await userEvent.click(screen.getByRole('button', { name: 'Open source 1' }))
    expect(onOpen).toHaveBeenCalledWith(citation)
  })

  it('does not turn [n] inside code into citations and does not render raw HTML', () => {
    render(
      <MessageBubble
        message={assistant({ citations: [], grounded: true, content: 'Use `items[2]` and <img src=x onerror=alert(1)>\n\n```\nargs[0]\n```' })}
      />,
    )
    expect(screen.queryByRole('button', { name: /Open source/ })).not.toBeInTheDocument()
    expect(document.querySelector('img')).toBeNull()
    expect(screen.getByText('args[0]')).toBeInTheDocument()
  })

  it('does not make javascript: links clickable', () => {
    render(<MessageBubble message={assistant({ content: '[click](javascript:alert(1))', citations: [] })} />)
    const link = screen.queryByRole('link')
    expect(link === null || !(link.getAttribute('href') ?? '').startsWith('javascript:')).toBe(true)
  })

  it('warns when an answer cites nothing, but not for a plain refusal', () => {
    const { rerender } = render(
      <MessageBubble message={assistant({ citations: [], grounded: false, content: 'Probably in Main.' })} />,
    )
    expect(screen.getByText(/unverified/i)).toBeInTheDocument()
    rerender(
      <MessageBubble
        message={assistant({ citations: [], grounded: false, content: "I couldn't find this in the indexed code." })}
      />,
    )
    expect(screen.queryByText(/unverified/i)).not.toBeInTheDocument()
  })

  it('marks stopped answers', () => {
    render(<MessageBubble message={assistant({ status: 'CANCELLED', citations: [], grounded: null })} />)
    expect(screen.getByText('Stopped.')).toBeInTheDocument()
  })
})

describe('ChatPanel streaming', () => {
  afterEach(() => vi.restoreAllMocks())

  it('creates a conversation, streams the answer, then shows validated citations', async () => {
    const created = vi.fn()
    const calls = mockBackend(() => sseResponse(streamEvents()))
    render(panel({ onConversationCreated: created }))
    await userEvent.type(screen.getByLabelText('Your question'), 'Where does it start?')
    await userEvent.click(screen.getByRole('button', { name: 'Send' }))

    // final text comes from the citations event: the invalid [9] is gone
    expect(await screen.findByText(/and \./)).toBeInTheDocument()
    expect(screen.getByText('Where does it start?')).toBeInTheDocument()
    expect(screen.getByText('src/main/java/App.java:10-24')).toBeInTheDocument()
    expect(screen.queryByText(/\[9\]/)).not.toBeInTheDocument()
    expect(calls).toEqual(['/api/repos/r1/conversations', '/api/conversations/conv-1/messages'])
    expect(created).toHaveBeenCalledWith('conv-1')
    await waitFor(() => expect(screen.getByRole('button', { name: 'Send' })).toBeInTheDocument())
  })

  it('sends Accept: text/event-stream', async () => {
    let accept = ''
    mockBackend((init) => {
      accept = new Headers(init?.headers).get('Accept') ?? ''
      return sseResponse(streamEvents())
    })
    render(panel({ conversationId: 'conv-1' }))
    await userEvent.type(screen.getByLabelText('Your question'), 'hi')
    await userEvent.click(screen.getByRole('button', { name: 'Send' }))
    await screen.findByText(/and \./)
    expect(accept).toBe('text/event-stream')
  })

  it('Stop aborts the request and keeps the partial answer marked as stopped', async () => {
    let signal: AbortSignal | null | undefined
    mockBackend((init) => {
      signal = init?.signal
      return openEndedSse([['start', { conversationId: 'conv-1', userMessageId: 'u1' }], ['token', { text: 'Partial answer' }]], init?.signal)
    })
    render(panel({ conversationId: 'conv-1' }))
    await userEvent.type(screen.getByLabelText('Your question'), 'long one')
    await userEvent.click(screen.getByRole('button', { name: 'Send' }))
    expect(await screen.findByText('Partial answer')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Stop' }))
    expect(await screen.findByText('Stopped.')).toBeInTheDocument()
    expect(signal?.aborted).toBe(true)
    expect(screen.getByText('Partial answer')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Send' })).toBeInTheDocument()
  })

  it('shows an error event from the server and removes the empty answer', async () => {
    mockBackend(() =>
      sseResponse([
        ['start', { conversationId: 'conv-1', userMessageId: 'u1' }],
        ['error', { code: 'PROVIDER_UNAVAILABLE', message: 'The model provider is unavailable.' }],
      ]),
    )
    render(panel({ conversationId: 'conv-1' }))
    await userEvent.type(screen.getByLabelText('Your question'), 'hello?')
    await userEvent.click(screen.getByRole('button', { name: 'Send' }))
    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('The model provider is unavailable.'))
    expect(screen.getByText('hello?')).toBeInTheDocument()
  })

  it('shows the JSON error message for a request rejected before streaming', async () => {
    mockBackend(
      () => new Response(JSON.stringify({ code: 'RATE_LIMITED', message: 'Too many questions right now.' }), { status: 429 }),
    )
    render(panel({ conversationId: 'conv-1' }))
    await userEvent.type(screen.getByLabelText('Your question'), 'hello?')
    await userEvent.click(screen.getByRole('button', { name: 'Send' }))
    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('Too many questions right now.'))
  })

  it('reports a dropped connection when the stream ends without a done event', async () => {
    mockBackend(() => sseResponse([['start', { conversationId: 'conv-1', userMessageId: 'u1' }], ['token', { text: 'Half an' }]]))
    render(panel({ conversationId: 'conv-1' }))
    await userEvent.type(screen.getByLabelText('Your question'), 'q')
    await userEvent.click(screen.getByRole('button', { name: 'Send' }))
    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent(/interrupted/i))
    expect(screen.getByText('Half an')).toBeInTheDocument()
  })

  it('shows saved messages passed in as history', () => {
    render(panel({ conversationId: 'conv-1', initialMessages: [assistant({ content: 'Earlier answer [1].' })] }))
    expect(screen.getByText(/Earlier answer/)).toBeInTheDocument()
    expect(screen.getByText('src/main/java/App.java:10-24')).toBeInTheDocument()
  })
})
