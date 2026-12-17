import { authFetch } from './auth'
import { errorFrom } from './errors'
import { readSse } from './sse'

export interface HealthResponse {
  status: string
  version: string
  db: string
}

export type RepoStatus = 'PENDING' | 'INDEXING' | 'READY' | 'FAILED'

export interface Repo {
  id: string
  url: string
  owner: string
  name: string
  defaultBranch: string | null
  status: RepoStatus
  lastIndexedCommitSha: string | null
  fileCount: number
  chunkCount: number
  errorMessage: string | null
  createdAt: string
}

export interface Citation {
  index: number
  chunkId: string
  path: string
  startLine: number
  endLine: number
  symbol: string | null
}

export interface Usage {
  inputTokens: number
  outputTokens: number
  model: string
  costUsd?: number
}

export interface Message {
  id: string
  role: 'user' | 'assistant'
  content: string
  citations: Citation[]
  usage: Usage | null
  grounded: boolean | null
  latencyMs: number | null
  status: string
  createdAt: string
}

export interface Conversation {
  id: string
  repoId: string
  title: string | null
  createdAt: string
}

export { ApiError } from './errors'

async function request<T>(method: string, path: string, body?: unknown, signal?: AbortSignal): Promise<T> {
  const res = await authFetch(`/api${path}`, {
    method,
    signal,
    headers: { Accept: 'application/json', ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}) },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  })
  if (!res.ok) throw await errorFrom(res)
  if (res.status === 204) return undefined as T
  return (await res.json()) as T
}

export const getHealth = (signal?: AbortSignal) => request<HealthResponse>('GET', '/health', undefined, signal)
export const listRepos = (signal?: AbortSignal) => request<Repo[]>('GET', '/repos', undefined, signal)
export const getRepo = (id: string, signal?: AbortSignal) => request<Repo>('GET', `/repos/${id}`, undefined, signal)
export type JobStatus = 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED'
export type JobStage = 'CLONING' | 'SCANNING' | 'EMBEDDING' | 'FINALIZING'

export interface Job {
  jobId: string
  status: JobStatus
  stage: JobStage | null
  progressPct: number
  mode: 'FULL' | 'INCREMENTAL' | null
  attempt: number
  filesDone: number
  filesTotal: number
  filesUnchanged: number
  filesRemoved: number
  error: string | null
}

export interface SubmitResponse {
  repo: Repo
  job: Job
}

export interface IndexStatus {
  status: RepoStatus
  errorMessage: string | null
  job: Job | null
}

/** Returns immediately (202): indexing runs on a background worker. */
export const submitRepo = (url: string) => request<SubmitResponse>('POST', '/repos', { url })
export const reindexRepo = (id: string, force: boolean) =>
  request<SubmitResponse>('POST', `/repos/${id}/reindex`, { force })
export const getIndexStatus = (id: string, signal?: AbortSignal) =>
  request<IndexStatus>('GET', `/repos/${id}/status`, undefined, signal)

export interface IndexStreamHandlers {
  onProgress: (e: { status: string; stage: JobStage | null; progressPct: number; filesDone: number; filesTotal: number; mode: string | null }) => void
  onDone: (e: { status: string; fileCount: number; chunkCount: number }) => void
  onError: (e: { code: string; message: string }) => void
}

/** Streams indexing progress (SSE over fetch). Resolves when the server ends the stream. */
export async function streamIndexStatus(repoId: string, handlers: IndexStreamHandlers, signal?: AbortSignal): Promise<void> {
  const res = await authFetch(`/api/repos/${repoId}/status/stream`, { signal, headers: { Accept: 'text/event-stream' } })
  if (!res.ok || !res.body) throw await errorFrom(res)
  await readSse(
    res.body,
    (ev) => {
      let data: unknown
      try {
        data = JSON.parse(ev.data)
      } catch {
        return
      }
      if (ev.event === 'progress') handlers.onProgress(data as Parameters<IndexStreamHandlers['onProgress']>[0])
      else if (ev.event === 'done') handlers.onDone(data as Parameters<IndexStreamHandlers['onDone']>[0])
      else if (ev.event === 'error') handlers.onError(data as Parameters<IndexStreamHandlers['onError']>[0])
    },
    signal,
  )
}
export const deleteRepo = (id: string) => request<void>('DELETE', `/repos/${id}`)
export const createConversation = (repoId: string) =>
  request<Conversation>('POST', `/repos/${repoId}/conversations`, {})
export const askQuestion = (conversationId: string, content: string) =>
  request<Message>('POST', `/conversations/${conversationId}/messages`, { content })

export interface ConversationDetail {
  id: string
  repoId: string
  title: string | null
  messages: Message[]
}

export interface TreeNode {
  name: string
  path: string
  type: 'dir' | 'file'
  size?: number
  language?: string
  children?: TreeNode[]
}

export interface FileContent {
  path: string
  language: string
  sizeBytes: number
  lineCount: number
  content: string
}

export const listConversations = (repoId: string, signal?: AbortSignal) =>
  request<Conversation[]>('GET', `/repos/${repoId}/conversations`, undefined, signal)
export const getConversation = (id: string, signal?: AbortSignal) =>
  request<ConversationDetail>('GET', `/conversations/${id}`, undefined, signal)
export const deleteConversation = (id: string) => request<void>('DELETE', `/conversations/${id}`)
export const getTree = (repoId: string, signal?: AbortSignal) =>
  request<TreeNode>('GET', `/repos/${repoId}/tree`, undefined, signal)
export const getFile = (repoId: string, path: string, signal?: AbortSignal) =>
  request<FileContent>('GET', `/repos/${repoId}/files?path=${encodeURIComponent(path)}`, undefined, signal)

export interface StreamHandlers {
  onStart?: (e: { conversationId: string; userMessageId: string }) => void
  onToken: (text: string) => void
  onCitations: (e: { citations: Citation[]; dropped: number; text: string }) => void
  onDone: (e: { messageId: string; usage: Usage; latencyMs: number; grounded: boolean; status: string }) => void
  onError: (e: { code: string; message: string }) => void
}

/**
 * Asks a question and streams the answer over SSE (fetch, not EventSource: we need a POST body and, from Phase 8,
 * an Authorization header). Request errors (400/404/409/429) arrive as normal JSON and are thrown as ApiError.
 * Aborting the signal closes the connection, which makes the server stop generating.
 */
export async function streamAnswer(
  conversationId: string,
  content: string,
  handlers: StreamHandlers,
  signal?: AbortSignal,
): Promise<void> {
  const res = await authFetch(`/api/conversations/${conversationId}/messages`, {
    method: 'POST',
    signal,
    headers: { Accept: 'text/event-stream', 'Content-Type': 'application/json' },
    body: JSON.stringify({ content }),
  })
  if (!res.ok || !res.body) throw await errorFrom(res)
  await readSse(
    res.body,
    (ev) => {
      let data: unknown
      try {
        data = JSON.parse(ev.data)
      } catch {
        return // ignore a malformed event rather than killing the stream
      }
      switch (ev.event) {
        case 'start':
          handlers.onStart?.(data as Parameters<NonNullable<StreamHandlers['onStart']>>[0])
          break
        case 'token':
          handlers.onToken((data as { text: string }).text)
          break
        case 'citations':
          handlers.onCitations(data as Parameters<StreamHandlers['onCitations']>[0])
          break
        case 'done':
          handlers.onDone(data as Parameters<StreamHandlers['onDone']>[0])
          break
        case 'error':
          handlers.onError(data as Parameters<StreamHandlers['onError']>[0])
          break
      }
    },
    signal,
  )
}

export interface UsageDay {
  day: string
  questions: number
  inputTokens: number
  outputTokens: number
  costUsd: number
}

export interface UsageResponse {
  limits: { maxQuestionsPerDay: number; maxTokensPerDay: number; maxReposPerUser: number }
  today: UsageDay
  repoCount: number
  daily: UsageDay[]
}

export const getUsage = (signal?: AbortSignal) => request<UsageResponse>('GET', '/usage?days=30', undefined, signal)
