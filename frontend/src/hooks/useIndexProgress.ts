import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { streamIndexStatus, type JobStage } from '../api/client'

export interface Progress {
  stage: JobStage | null
  progressPct: number
  filesDone: number
  filesTotal: number
  mode: string | null
}

export type Outcome = { kind: 'done'; fileCount: number; chunkCount: number } | { kind: 'error'; message: string } | null

/**
 * Follows the SSE progress stream of one repository while `enabled`. When the job ends the repo, status, file tree
 * and history queries are refreshed. If the stream drops, polling elsewhere keeps the UI correct.
 */
export function useIndexProgress(repoId: string, enabled: boolean) {
  const qc = useQueryClient()
  const [progress, setProgress] = useState<Progress | null>(null)
  const [outcome, setOutcome] = useState<Outcome>(null)

  useEffect(() => {
    if (!enabled) return
    const controller = new AbortController()
    setOutcome(null)
    const refresh = () => {
      void qc.invalidateQueries({ queryKey: ['repos'] })
      void qc.invalidateQueries({ queryKey: ['status', repoId] })
      void qc.invalidateQueries({ queryKey: ['tree', repoId] })
      void qc.invalidateQueries({ queryKey: ['file', repoId] })
    }
    streamIndexStatus(
      repoId,
      {
        onProgress: (e) =>
          setProgress({ stage: e.stage, progressPct: e.progressPct, filesDone: e.filesDone, filesTotal: e.filesTotal, mode: e.mode }),
        onDone: (e) => {
          setOutcome({ kind: 'done', fileCount: e.fileCount, chunkCount: e.chunkCount })
          refresh()
        },
        onError: (e) => {
          setOutcome({ kind: 'error', message: e.message })
          refresh()
        },
      },
      controller.signal,
    ).catch(() => {
      /* aborted or dropped: the polling queries take over */
    })
    return () => controller.abort()
  }, [repoId, enabled, qc])

  return { progress, outcome }
}
