import { useIndexProgress } from '../hooks/useIndexProgress'
import type { JobStage } from '../api/client'

const STAGE_LABEL: Record<JobStage, string> = {
  CLONING: 'Cloning the repository',
  SCANNING: 'Scanning files',
  EMBEDDING: 'Embedding files',
  FINALIZING: 'Finishing up',
}

/** Live progress bar for one repository's indexing job. */
export default function IndexProgress({ repoId }: { repoId: string }) {
  const { progress } = useIndexProgress(repoId, true)
  const pct = progress?.progressPct ?? 0
  const label = progress?.stage ? STAGE_LABEL[progress.stage] : 'Queued'
  const detail =
    progress?.stage === 'EMBEDDING' && progress.filesTotal > 0 ? ` (${progress.filesDone}/${progress.filesTotal} files)` : ''
  return (
    <div className="mt-1 space-y-1">
      <div
        role="progressbar"
        aria-label="Indexing progress"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={pct}
        className="h-2 w-full overflow-hidden rounded bg-gray-200"
      >
        <div className="h-full bg-blue-600 transition-all" style={{ width: `${pct}%` }} />
      </div>
      <p className="text-xs text-gray-600">
        {label}
        {detail}
        {progress?.mode === 'INCREMENTAL' && ' · updating changed files only'}
      </p>
    </div>
  )
}
