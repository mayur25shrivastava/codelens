import { useCallback, useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router-dom'
import { ApiError, type Citation } from '../api/client'
import CodeViewer, { type ViewerTarget } from '../components/CodeViewer'
import ConversationSidebar from '../components/ConversationSidebar'
import ConversationView from '../components/ConversationView'
import FileTree from '../components/FileTree'
import { StatusBadge } from '../components/RepoList'
import IndexProgress from '../components/IndexProgress'
import { useIndexStatus, useRepo, useReindex } from '../hooks/useRepos'
import { useTree } from '../hooks/useRepoData'

type Tab = 'chats' | 'files'

export default function RepoPage() {
  const { id = '' } = useParams()
  const { data: repo, isPending, error } = useRepo(id)

  if (isPending) return <p className="text-gray-500">Loading...</p>
  if (error || !repo) {
    const notFound = error instanceof ApiError && error.status === 404
    return (
      <p role="alert" className="text-red-700">
        {notFound ? 'Repository not found.' : 'Could not load this repository.'}{' '}
        <Link to="/" className="underline">
          Back
        </Link>
      </p>
    )
  }

  return (
    <section className="space-y-4">
      <div>
        <Link to="/" className="text-sm text-blue-700 underline">
          All repositories
        </Link>
        <div className="mt-1 flex items-center gap-2">
          <h1 className="text-2xl font-bold">
            {repo.owner}/{repo.name}
          </h1>
          <StatusBadge status={repo.status} />
        </div>
        {repo.lastIndexedCommitSha && (
          <p className="text-sm text-gray-500">Indexed commit {repo.lastIndexedCommitSha.slice(0, 7)}</p>
        )}
      </div>
      <IndexingControls repoId={repo.id} status={repo.status} errorMessage={repo.errorMessage} />
      {repo.status === 'READY' ? (
        <Workspace repoId={repo.id} />
      ) : (
        <p className="text-gray-600">
          {repo.status === 'FAILED' ? 'Indexing failed.' : 'This repository is not ready for questions yet.'}
        </p>
      )}
    </section>
  )
}

/** Progress while a job runs, re-index buttons otherwise, and any error from the last run. */
function IndexingControls({ repoId, status, errorMessage }: { repoId: string; status: string; errorMessage: string | null }) {
  const { data } = useIndexStatus(repoId)
  const reindex = useReindex(repoId)
  const jobActive = data?.job?.status === 'QUEUED' || data?.job?.status === 'RUNNING'
  const active = jobActive || status === 'PENDING' || status === 'INDEXING' || reindex.isPending

  return (
    <div className="space-y-2">
      {active ? (
        /* keyed by job: a new job needs a new stream */ <IndexProgress key={data?.job?.jobId} repoId={repoId} />
      ) : (
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={() => reindex.mutate(false)}
            className="rounded border px-3 py-1 text-sm hover:bg-gray-50"
            title="Re-reads the repository and re-embeds only new, changed or removed files"
          >
            Update index
          </button>
          <button
            type="button"
            onClick={() => {
              if (window.confirm('Rebuild everything from scratch? The repository cannot be queried until it finishes.')) {
                reindex.mutate(true)
              }
            }}
            className="rounded border px-3 py-1 text-sm hover:bg-gray-50"
          >
            Rebuild from scratch
          </button>
        </div>
      )}
      {reindex.error && (
        <p role="alert" className="text-sm text-red-700">
          {reindex.error instanceof ApiError ? reindex.error.message : 'Could not start re-indexing.'}
        </p>
      )}
      {!active && errorMessage && (
        <p role="alert" className="text-sm text-amber-800">
          {errorMessage}
        </p>
      )}
    </div>
  )
}

/** History + files on the left, chat in the middle, code viewer on the right. The open chat lives in ?c=. */
function Workspace({ repoId }: { repoId: string }) {
  const [params, setParams] = useSearchParams()
  const urlConversation = params.get('c')
  // `key` re-creates the chat only when the user picks another conversation, not when a new one is created
  // by the first question (that would throw away the answer that is streaming in).
  const [chat, setChat] = useState({ key: 0, initialId: urlConversation })
  const [currentId, setCurrentId] = useState<string | null>(urlConversation)
  const [tab, setTab] = useState<Tab>('chats')
  const [viewer, setViewer] = useState<ViewerTarget | null>(null)

  const setUrl = useCallback(
    (conversationId: string | null) => {
      setParams(
        (prev) => {
          const next = new URLSearchParams(prev)
          if (conversationId) next.set('c', conversationId)
          else next.delete('c')
          return next
        },
        { replace: true },
      )
    },
    [setParams],
  )

  const select = (conversationId: string | null) => {
    setChat((c) => ({ key: c.key + 1, initialId: conversationId }))
    setCurrentId(conversationId)
    setUrl(conversationId)
  }

  const onCreated = useCallback(
    (conversationId: string) => {
      setCurrentId(conversationId)
      setUrl(conversationId)
    },
    [setUrl],
  )

  const openCitation = useCallback((c: Citation) => {
    setViewer({ path: c.path, startLine: c.startLine, endLine: c.endLine, nonce: Date.now() })
  }, [])

  return (
    <div className="grid gap-4 lg:grid-cols-[240px_minmax(0,1fr)_minmax(0,1fr)]">
      <aside className="space-y-2">
        <div role="tablist" className="flex gap-1 border-b">
          {(['chats', 'files'] as const).map((t) => (
            <button
              key={t}
              role="tab"
              type="button"
              aria-selected={tab === t}
              onClick={() => setTab(t)}
              className={`px-3 py-1 text-sm capitalize ${tab === t ? 'border-b-2 border-blue-600 font-semibold' : 'text-gray-600'}`}
            >
              {t === 'chats' ? 'Chats' : 'Files'}
            </button>
          ))}
        </div>
        <div className="max-h-[70vh] overflow-y-auto">
          {tab === 'chats' ? (
            <ConversationSidebar
              repoId={repoId}
              activeId={currentId}
              onSelect={select}
              onNew={() => select(null)}
              onDeleted={(deleted) => {
                if (deleted === currentId) select(null)
              }}
            />
          ) : (
            <TreePane repoId={repoId} selectedPath={viewer?.path ?? null} onOpen={(path) => setViewer({ path, nonce: Date.now() })} />
          )}
        </div>
      </aside>
      <ConversationView
        key={chat.key}
        repoId={repoId}
        initialId={chat.initialId}
        onCreated={onCreated}
        onOpenCitation={openCitation}
      />
      <div>
        {viewer ? (
          <CodeViewer repoId={repoId} target={viewer} onClose={() => setViewer(null)} />
        ) : (
          <div className="flex h-full min-h-[200px] items-center justify-center rounded border border-dashed p-4 text-center text-sm text-gray-500">
            Click a source in an answer, or pick a file, to view the code here.
          </div>
        )}
      </div>
    </div>
  )
}

function TreePane({ repoId, selectedPath, onOpen }: { repoId: string; selectedPath: string | null; onOpen: (p: string) => void }) {
  const { data, isPending, error } = useTree(repoId)
  if (isPending) return <p className="text-sm text-gray-500">Loading...</p>
  if (error || !data)
    return (
      <p role="alert" className="text-sm text-red-700">
        Could not load the file tree.
      </p>
    )
  return <FileTree root={data} selectedPath={selectedPath} onOpen={onOpen} />
}
