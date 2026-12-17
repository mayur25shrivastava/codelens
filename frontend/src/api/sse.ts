/** Incremental Server-Sent Events parser. Feed it decoded text in any chunking; it emits whole events. */
export interface SseEvent {
  event: string
  data: string
}

export class SseParser {
  private buffer = ''
  private eventName = ''
  private dataLines: string[] = []

  push(chunk: string): SseEvent[] {
    this.buffer += chunk
    const events: SseEvent[] = []
    // A line ends at \n, \r\n or a lone \r. A trailing \r may be half of \r\n, so it waits for the next chunk.
    let match: RegExpExecArray | null
    const lineEnd = /\r\n|\n|\r(?!$)/g
    let start = 0
    while ((match = lineEnd.exec(this.buffer)) !== null) {
      const line = this.buffer.slice(start, match.index)
      start = match.index + match[0].length
      const ev = this.line(line)
      if (ev) events.push(ev)
    }
    this.buffer = this.buffer.slice(start)
    return events
  }

  private line(line: string): SseEvent | null {
    if (line === '') {
      if (this.dataLines.length === 0) {
        this.eventName = ''
        return null
      }
      const ev = { event: this.eventName || 'message', data: this.dataLines.join('\n') }
      this.eventName = ''
      this.dataLines = []
      return ev
    }
    if (line.startsWith(':')) return null // comment / heartbeat
    const colon = line.indexOf(':')
    const field = colon === -1 ? line : line.slice(0, colon)
    let value = colon === -1 ? '' : line.slice(colon + 1)
    if (value.startsWith(' ')) value = value.slice(1)
    if (field === 'event') this.eventName = value
    else if (field === 'data') this.dataLines.push(value)
    return null
  }
}

export async function readSse(
  body: ReadableStream<Uint8Array>,
  onEvent: (event: SseEvent) => void,
  signal?: AbortSignal,
): Promise<void> {
  const reader = body.getReader()
  const decoder = new TextDecoder()
  const parser = new SseParser()
  const onAbort = () => void reader.cancel().catch(() => undefined)
  signal?.addEventListener('abort', onAbort)
  try {
    for (;;) {
      const { done, value } = await reader.read()
      if (done) break
      for (const ev of parser.push(decoder.decode(value, { stream: true }))) onEvent(ev)
    }
    for (const ev of parser.push(decoder.decode())) onEvent(ev)
  } finally {
    signal?.removeEventListener('abort', onAbort)
  }
}
