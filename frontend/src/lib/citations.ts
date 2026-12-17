import type { Citation } from '../api/client'

const CODE = /```[\s\S]*?```|`[^`\n]*`/g
// Same rule as the server: not glued to a word or ")", so items[2] and fn(x)[1] are not citations.
const MARKER = /(?<![\w)])\[(\d+(?:\s*,\s*\d+)*)\]/g

export const CITE_SCHEME = 'cite:'

/** Turns [n] markers outside code into markdown links `[n](cite:n)` so the renderer can make them clickable. */
export function linkifyCitations(text: string): string {
  const link = (segment: string) =>
    segment.replace(MARKER, (_m, group: string) =>
      group
        .split(/\s*,\s*/)
        .map((n) => `[${n}](${CITE_SCHEME}${n})`)
        .join(''),
    )
  let out = ''
  let pos = 0
  for (const m of text.matchAll(CODE)) {
    out += link(text.slice(pos, m.index)) + m[0]
    pos = m.index + m[0].length
  }
  return out + link(text.slice(pos))
}

export function citationLabel(c: Citation): string {
  const lines = c.startLine === c.endLine ? `${c.startLine}` : `${c.startLine}-${c.endLine}`
  return `${c.path}:${lines}`
}
