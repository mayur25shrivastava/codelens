import { useCallback, useEffect, useRef, useState } from 'react'
import { ApiError, createConversation, streamAnswer, type Message } from '../api/client'

const STREAMING_ID = 'streaming'

function blank(role: Message['role'], id: string, content: string): Message {
  return {
    id,
    role,
    content,
    citations: [],
    usage: null,
    grounded: null,
    latencyMs: null,
    status: 'COMPLETE',
    createdAt: new Date().toISOString(),
  }
}

interface Options {
  repoId: string
  conversationId: string | null
  initialMessages: Message[]
  /** Called once when a new conversation is created by the first question. */
  onConversationCreated?: (id: string) => void
  /** Called after an answer finished, was stopped, or failed (e.g. to refresh the history list). */
  onSettled?: () => void
}

/** Chat state and the streaming lifecycle for one conversation. Remount (key) to switch conversations. */
export function useChat({ repoId, conversationId, initialMessages, onConversationCreated, onSettled }: Options) {
  const [messages, setMessages] = useState<Message[]>(initialMessages)
  const [streaming, setStreaming] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const convRef = useRef<string | null>(conversationId)
  const abortRef = useRef<AbortController | null>(null)
  const busy = useRef(false)

  useEffect(() => () => abortRef.current?.abort(), [])

  const patchStreaming = useCallback((fn: (m: Message) => Message) => {
    setMessages((prev) => prev.map((m) => (m.id === STREAMING_ID ? fn(m) : m)))
  }, [])

  const send = useCallback(
    async (text: string) => {
      const question = text.trim()
      if (!question || busy.current) return
      busy.current = true
      setError(null)
      setStreaming(true)
      const controller = new AbortController()
      abortRef.current = controller
      setMessages((prev) => [...prev, blank('user', `local-${Date.now()}`, question), blank('assistant', STREAMING_ID, '')])
      let finished = false
      try {
        if (!convRef.current) {
          convRef.current = (await createConversation(repoId)).id
          onConversationCreated?.(convRef.current)
        }
        await streamAnswer(
          convRef.current,
          question,
          {
            onToken: (t) => patchStreaming((m) => ({ ...m, content: m.content + t })),
            onCitations: (e) => patchStreaming((m) => ({ ...m, content: e.text, citations: e.citations })),
            onDone: (e) => {
              finished = true
              patchStreaming((m) => ({
                ...m,
                id: e.messageId,
                usage: e.usage,
                grounded: e.grounded,
                latencyMs: e.latencyMs,
                status: e.status,
              }))
            },
            onError: (e) => {
              finished = true
              setError(e.message)
              patchStreaming((m) => ({ ...m, status: 'FAILED' }))
            },
          },
          controller.signal,
        )
        if (controller.signal.aborted) {
          // Stop was pressed: readSse cancels its reader on abort, which ends the stream quietly.
          patchStreaming((m) => ({ ...m, status: 'CANCELLED' }))
        } else if (!finished) {
          // Stream ended without a done/error event: the connection dropped.
          setError('The connection was interrupted before the answer finished.')
          patchStreaming((m) => ({ ...m, status: 'FAILED' }))
        }
      } catch (e) {
        if (controller.signal.aborted) {
          patchStreaming((m) => ({ ...m, status: 'CANCELLED' }))
        } else {
          setError(e instanceof ApiError ? e.message : 'Something went wrong. Please try again.')
          patchStreaming((m) => ({ ...m, status: 'FAILED' }))
        }
      } finally {
        // An answer with nothing in it is not worth keeping on screen; the question stays.
        setMessages((prev) => prev.filter((m) => !(m.id === STREAMING_ID && m.content === '')))
        // A message still marked as streaming (stopped/failed) gets a stable key.
        setMessages((prev) => prev.map((m) => (m.id === STREAMING_ID ? { ...m, id: `partial-${Date.now()}` } : m)))
        abortRef.current = null
        busy.current = false
        setStreaming(false)
        onSettled?.()
      }
    },
    [repoId, onConversationCreated, onSettled, patchStreaming],
  )

  const stop = useCallback(() => abortRef.current?.abort(), [])

  return { messages, streaming, error, send, stop }
}
