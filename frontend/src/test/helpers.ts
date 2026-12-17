import type { Message } from '../api/client'

const encoder = new TextEncoder()

export function sseText(events: Array<[string, unknown]>): string {
  return events.map(([name, data]) => `event: ${name}\ndata: ${JSON.stringify(data)}\n\n`).join('')
}

/** A streaming Response whose body is the given text split into fixed-size chunks. */
export function sseResponse(events: Array<[string, unknown]>, chunkSize = 17): Response {
  const bytes = encoder.encode(sseText(events))
  const stream = new ReadableStream<Uint8Array>({
    start(controller) {
      for (let i = 0; i < bytes.length; i += chunkSize) controller.enqueue(bytes.slice(i, i + chunkSize))
      controller.close()
    },
  })
  return new Response(stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } })
}

/** A Response that emits the given events and then stays open until aborted (for Stop tests). */
export function openEndedSse(events: Array<[string, unknown]>, signal?: AbortSignal | null): Response {
  const bytes = encoder.encode(sseText(events))
  const stream = new ReadableStream<Uint8Array>({
    start(controller) {
      controller.enqueue(bytes)
      signal?.addEventListener('abort', () => {
        try {
          controller.error(new DOMException('aborted', 'AbortError'))
        } catch {
          /* already closed */
        }
      })
    },
  })
  return new Response(stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } })
}

export const citation = {
  index: 1,
  chunkId: 'c1',
  path: 'src/main/java/App.java',
  startLine: 10,
  endLine: 24,
  symbol: 'App.main',
}

export function assistant(overrides: Partial<Message> = {}): Message {
  return {
    id: 'm1',
    role: 'assistant',
    content: 'Startup happens in App.main [1].',
    citations: [citation],
    usage: null,
    grounded: true,
    latencyMs: 12,
    status: 'COMPLETE',
    createdAt: '2026-12-05T00:00:00Z',
    ...overrides,
  }
}
