import { useQueryClient } from '@tanstack/react-query'
import { useCallback } from 'react'
import { ApiError, type Citation } from '../api/client'
import { useConversation } from '../hooks/useRepoData'
import ChatPanel from './ChatPanel'

interface Props {
  repoId: string
  /** Existing conversation to load, or null for a new chat. Remount (key) to switch. */
  initialId: string | null
  onCreated: (id: string) => void
  onOpenCitation: (c: Citation) => void
}

/** Loads a saved conversation (if any), then hands its messages to the chat panel. */
export default function ConversationView({ repoId, initialId, onCreated, onOpenCitation }: Props) {
  const qc = useQueryClient()
  const { data, isPending, error } = useConversation(initialId)
  const onSettled = useCallback(() => void qc.invalidateQueries({ queryKey: ['conversations', repoId] }), [qc, repoId])

  if (initialId !== null && isPending) return <p className="text-gray-500">Loading conversation...</p>
  if (initialId !== null && (error || !data)) {
    return (
      <p role="alert" className="text-red-700">
        {error instanceof ApiError && error.status === 404
          ? 'This conversation no longer exists.'
          : 'Could not load this conversation.'}
      </p>
    )
  }
  return (
    <ChatPanel
      repoId={repoId}
      conversationId={initialId}
      initialMessages={data?.messages ?? []}
      onConversationCreated={onCreated}
      onSettled={onSettled}
      onOpenCitation={onOpenCitation}
    />
  )
}
