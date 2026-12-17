import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { deleteRepo, getIndexStatus, getRepo, listRepos, reindexRepo, submitRepo, type Repo } from '../api/client'

const isActive = (r: Repo) => r.status === 'PENDING' || r.status === 'INDEXING'

/** While anything is indexing the list is also polled, as a safety net next to the live progress stream. */
export function useRepos() {
  return useQuery({
    queryKey: ['repos'],
    queryFn: ({ signal }) => listRepos(signal),
    refetchInterval: (q) => (q.state.data?.some(isActive) ? 3000 : false),
  })
}

export function useRepo(id: string) {
  return useQuery({
    queryKey: ['repos', id],
    queryFn: ({ signal }) => getRepo(id, signal),
    refetchInterval: (q) => (q.state.data && isActive(q.state.data) ? 3000 : false),
  })
}

/** Latest indexing job of a repo. Polled while a job is queued or running. */
export function useIndexStatus(id: string) {
  return useQuery({
    queryKey: ['status', id],
    queryFn: ({ signal }) => getIndexStatus(id, signal),
    refetchInterval: (q) => {
      const job = q.state.data?.job
      return job && (job.status === 'QUEUED' || job.status === 'RUNNING') ? 3000 : false
    },
  })
}

export function useReindex(id: string) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (force: boolean) => reindexRepo(id, force),
    onSettled: () => {
      void qc.invalidateQueries({ queryKey: ['status', id] })
      void qc.invalidateQueries({ queryKey: ['repos'] })
    },
  })
}

/** Returns as soon as the job is queued (202); progress comes from the status stream. */
export function useSubmitRepo() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (url: string) => submitRepo(url),
    onSettled: () => qc.invalidateQueries({ queryKey: ['repos'] }),
  })
}

export function useDeleteRepo() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (id: string) => deleteRepo(id),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['repos'] }),
  })
}
