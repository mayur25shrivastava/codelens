import type { Citation } from '../api/client'
import { citationLabel } from '../lib/citations'

export default function CitationChip({ citation, onOpen }: { citation: Citation; onOpen?: (c: Citation) => void }) {
  return (
    <button
      type="button"
      onClick={() => onOpen?.(citation)}
      className="inline-flex max-w-full items-center gap-1 rounded border border-blue-200 bg-blue-50 px-2 py-0.5 text-xs text-blue-900 hover:bg-blue-100"
      title={citation.symbol ?? citation.path}
    >
      <span className="font-semibold">[{citation.index}]</span>
      <span className="truncate font-mono">{citationLabel(citation)}</span>
    </button>
  )
}
