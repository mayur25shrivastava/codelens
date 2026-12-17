import { useEffect, useRef } from 'react'
import { ApiError } from '../api/client'
import { useFile } from '../hooks/useRepoData'

export interface ViewerTarget {
  path: string
  startLine?: number
  endLine?: number
  /** Changes on every click so opening the same range again scrolls to it again. */
  nonce: number
}

/** Read-only file view with line numbers. Content is rendered as text only (never as HTML). */
export default function CodeViewer({ repoId, target, onClose }: { repoId: string; target: ViewerTarget; onClose: () => void }) {
  const { data, isPending, error } = useFile(repoId, target.path)
  const firstHighlighted = useRef<HTMLDivElement | null>(null)

  useEffect(() => {
    firstHighlighted.current?.scrollIntoView?.({ block: 'center' }) // not implemented in jsdom
  }, [data, target.nonce])

  const lines = data ? splitLines(data.content) : []
  const start = target.startLine
  const end = target.endLine ?? target.startLine

  return (
    <div className="flex h-full min-h-[420px] flex-col rounded border bg-white">
      <div className="flex items-center justify-between gap-2 border-b bg-gray-50 px-3 py-2">
        <div className="min-w-0">
          <p className="truncate font-mono text-sm" title={target.path}>
            {target.path}
          </p>
          {start !== undefined && (
            <p className="text-xs text-gray-500">{start === end ? `Line ${start}` : `Lines ${start}-${end}`}</p>
          )}
        </div>
        <button type="button" onClick={onClose} className="rounded border px-2 py-0.5 text-sm hover:bg-gray-100">
          Close
        </button>
      </div>
      <div className="flex-1 overflow-auto font-mono text-xs leading-5">
        {isPending && <p className="p-3 text-gray-500">Loading...</p>}
        {error && (
          <p role="alert" className="p-3 text-red-700">
            {error instanceof ApiError && error.status === 404
              ? 'This file is not in the index.'
              : 'Could not load this file.'}
          </p>
        )}
        {data &&
          lines.map((line, i) => {
            const n = i + 1
            const highlighted = start !== undefined && end !== undefined && n >= start && n <= end
            return (
              <div
                key={n}
                data-line={n}
                data-highlighted={highlighted ? 'true' : undefined}
                ref={highlighted && n === start ? firstHighlighted : undefined}
                className={`flex ${highlighted ? 'bg-yellow-100' : ''}`}
              >
                <span className="w-12 shrink-0 select-none pr-3 text-right text-gray-400">{n}</span>
                <span className="whitespace-pre pr-3">{line === '' ? ' ' : line}</span>
              </div>
            )
          })}
      </div>
    </div>
  )
}

/** Same convention as the server: a trailing newline does not add an empty last line. */
export function splitLines(content: string): string[] {
  if (content === '') return []
  const lines = content.split('\n')
  if (content.endsWith('\n')) lines.pop()
  return lines.map((l) => (l.endsWith('\r') ? l.slice(0, -1) : l))
}
