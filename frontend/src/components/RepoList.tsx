import { Link } from 'react-router-dom'
import type { Repo, RepoStatus } from '../api/client'
import { useDeleteRepo, useRepos } from '../hooks/useRepos'
import IndexProgress from './IndexProgress'

const STATUS_STYLES: Record<RepoStatus, string> = {
  PENDING: 'bg-gray-100 text-gray-700',
  INDEXING: 'bg-yellow-100 text-yellow-800',
  READY: 'bg-green-100 text-green-800',
  FAILED: 'bg-red-100 text-red-800',
}

export function StatusBadge({ status }: { status: RepoStatus }) {
  return <span className={`rounded px-2 py-0.5 text-xs font-medium ${STATUS_STYLES[status]}`}>{status}</span>
}

function RepoRow({ repo }: { repo: Repo }) {
  const del = useDeleteRepo()
  return (
    <li className="flex items-center justify-between gap-3 rounded border bg-white p-3">
      <div className="min-w-0 flex-1">
        <div className="flex items-center gap-2">
          {repo.status === 'READY' ? (
            <Link to={`/repos/${repo.id}`} className="truncate font-medium text-blue-700 underline">
              {repo.owner}/{repo.name}
            </Link>
          ) : (
            <span className="truncate font-medium">
              {repo.owner}/{repo.name}
            </span>
          )}
          <StatusBadge status={repo.status} />
        </div>
        {repo.status === 'PENDING' || repo.status === 'INDEXING' ? (
          <IndexProgress repoId={repo.id} />
        ) : (
          <p className="text-sm text-gray-500">
            {repo.status === 'READY'
              ? `${repo.fileCount} files · ${repo.chunkCount} chunks`
              : (repo.errorMessage ?? 'Not ready')}
          </p>
        )}
      </div>
      <button
        onClick={() => del.mutate(repo.id)}
        disabled={del.isPending}
        className="text-sm text-red-700 underline disabled:opacity-50"
        aria-label={`Delete ${repo.owner}/${repo.name}`}
      >
        Delete
      </button>
    </li>
  )
}

export default function RepoList() {
  const { data, isPending, isError } = useRepos()
  if (isPending) return <p className="text-gray-500">Loading repositories...</p>
  if (isError) return <p role="alert" className="text-red-700">Could not load repositories.</p>
  if (data.length === 0) return <p className="text-gray-500">No repositories yet. Index one above to get started.</p>
  return (
    <ul className="space-y-2">
      {data.map((r) => (
        <RepoRow key={r.id} repo={r} />
      ))}
    </ul>
  )
}
