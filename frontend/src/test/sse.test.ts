import { describe, expect, it } from 'vitest'
import { readSse, SseParser, type SseEvent } from '../api/sse'
import { linkifyCitations } from '../lib/citations'

describe('SseParser', () => {
  it('parses events regardless of chunk boundaries', () => {
    const text = 'event: token\ndata: {"text":"a"}\n\nevent: done\ndata: {"x":1}\n\n'
    for (const size of [1, 2, 3, 7, text.length]) {
      const p = new SseParser()
      const out: SseEvent[] = []
      for (let i = 0; i < text.length; i += size) out.push(...p.push(text.slice(i, i + size)))
      expect(out).toEqual([
        { event: 'token', data: '{"text":"a"}' },
        { event: 'done', data: '{"x":1}' },
      ])
    }
  })

  it('handles CRLF (including a split CR LF), comments, multi-line data and default event name', () => {
    const p = new SseParser()
    const out = [...p.push(': ping\r\n\r\ndata: one\r'), ...p.push('\ndata: two\r\n\r\n')]
    expect(out).toEqual([{ event: 'message', data: 'one\ntwo' }])
  })

  it('ignores blank lines without data and does not leak the event name into the next event', () => {
    const p = new SseParser()
    const out = [...p.push('event: lonely\n\ndata: x\n\n')]
    expect(out).toEqual([{ event: 'message', data: 'x' }])
  })

  it('does not emit an event that was never terminated', () => {
    expect(new SseParser().push('event: token\ndata: partial')).toEqual([])
  })
})

describe('readSse', () => {
  it('decodes multi-byte characters split across chunks', async () => {
    const bytes = new TextEncoder().encode('event: token\ndata: {"text":"héllo €"}\n\n')
    const stream = new ReadableStream<Uint8Array>({
      start(c) {
        for (let i = 0; i < bytes.length; i++) c.enqueue(bytes.slice(i, i + 1)) // one byte at a time
        c.close()
      },
    })
    const events: SseEvent[] = []
    await readSse(stream, (e) => events.push(e))
    expect(JSON.parse(events[0].data)).toEqual({ text: 'héllo €' })
  })
})

describe('linkifyCitations', () => {
  it('links markers, groups and ignores code and glued markers', () => {
    expect(linkifyCitations('See [1] and [2, 3].')).toBe('See [1](cite:1) and [2](cite:2)[3](cite:3).')
    expect(linkifyCitations('Use `a[1]` and items[2] and f(x)[3]')).toBe('Use `a[1]` and items[2] and f(x)[3]')
    expect(linkifyCitations('```\nx[1]\n```\nthen [4]')).toBe('```\nx[1]\n```\nthen [4](cite:4)')
  })
})
