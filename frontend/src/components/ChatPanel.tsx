import { FormEvent, useEffect, useRef, useState } from 'react'
import type { Citation, Message } from '../api/client'
import { useChat } from '../hooks/useChat'
import MessageBubble from './MessageBubble'

const SAMPLE_QUESTIONS = [
  'What does this project do?',
  'Where is the main entry point?',
  'How is configuration handled?',
]

interface Props {
  repoId: string
  conversationId: string | null
  initialMessages: Message[]
  onConversationCreated?: (id: string) => void
  onSettled?: () => void
  onOpenCitation?: (c: Citation) => void
}

export default function ChatPanel({
  repoId,
  conversationId,
  initialMessages,
  onConversationCreated,
  onSettled,
  onOpenCitation,
}: Props) {
  const { messages, streaming, error, send, stop } = useChat({
    repoId,
    conversationId,
    initialMessages,
    onConversationCreated,
    onSettled,
  })
  const [input, setInput] = useState('')
  const bottom = useRef<HTMLDivElement>(null)

  useEffect(() => {
    bottom.current?.scrollIntoView?.({ block: 'end' }) // not implemented in jsdom
  }, [messages])

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    const q = input
    setInput('')
    void send(q)
  }

  return (
    <div className="flex h-full min-h-[420px] flex-col gap-3">
      <div className="flex-1 space-y-3 overflow-y-auto rounded border bg-gray-100 p-3" aria-live="polite">
        {messages.length === 0 && (
          <div className="space-y-2">
            <p className="text-gray-600">Ask a question about this repository, for example:</p>
            <div className="flex flex-wrap gap-2">
              {SAMPLE_QUESTIONS.map((q) => (
                <button
                  key={q}
                  type="button"
                  onClick={() => void send(q)}
                  className="rounded border bg-white px-2 py-1 text-sm hover:bg-gray-50"
                >
                  {q}
                </button>
              ))}
            </div>
          </div>
        )}
        {messages.map((m) => (
          <MessageBubble
            key={m.id}
            message={m}
            streaming={streaming && m.id === 'streaming'}
            onOpenCitation={onOpenCitation}
          />
        ))}
        <div ref={bottom} />
      </div>
      {error && (
        <p role="alert" className="text-sm text-red-700">
          {error}
        </p>
      )}
      <form onSubmit={onSubmit} className="flex gap-2">
        <label htmlFor="question" className="sr-only">
          Your question
        </label>
        <input
          id="question"
          value={input}
          onChange={(e) => setInput(e.target.value)}
          placeholder="Where is authentication handled?"
          maxLength={2000}
          className="flex-1 rounded border border-gray-300 px-3 py-2"
          disabled={streaming}
        />
        {streaming ? (
          <button type="button" onClick={stop} className="rounded bg-gray-700 px-4 py-2 text-white">
            Stop
          </button>
        ) : (
          <button
            type="submit"
            disabled={!input.trim()}
            className="rounded bg-blue-600 px-4 py-2 text-white disabled:opacity-50"
          >
            Send
          </button>
        )}
      </form>
    </div>
  )
}
