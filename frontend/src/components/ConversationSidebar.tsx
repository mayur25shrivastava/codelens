import { ApiError } from '../api/client'
import { useConversations, useDeleteConversation } from '../hooks/useRepoData'

interface Props {
  repoId: string
  activeId: string | null
  onSelect: (id: string) => void
  onNew: () => void
  onDeleted: (id: string) => void
}

export default function ConversationSidebar({ repoId, activeId, onSelect, onNew, onDeleted }: Props) {
  const { data, isPending, error } = useConversations(repoId)
  const del = useDeleteConversation(repoId)

  return (
    <div className="space-y-2">
      <button
        type="button"
        onClick={onNew}
        className="w-full rounded border border-blue-600 px-2 py-1 text-sm text-blue-700 hover:bg-blue-50"
      >
        New chat
      </button>
      {isPending && <p className="text-sm text-gray-500">Loading...</p>}
      {error && (
        <p role="alert" className="text-sm text-red-700">
          {error instanceof ApiError ? error.message : 'Could not load conversations.'}
        </p>
      )}
      {data && data.length === 0 && <p className="text-sm text-gray-500">No conversations yet.</p>}
      <ul aria-label="Conversations" className="space-y-1">
        {data?.map((c) => (
          <li key={c.id} className="flex items-center gap-1">
            <button
              type="button"
              onClick={() => onSelect(c.id)}
              aria-current={c.id === activeId ? 'true' : undefined}
              className={`min-w-0 flex-1 truncate rounded px-2 py-1 text-left text-sm hover:bg-gray-100 ${
                c.id === activeId ? 'bg-blue-100 font-semibold' : ''
              }`}
              title={c.title ?? 'Untitled'}
            >
              {c.title ?? 'Untitled'}
            </button>
            <button
              type="button"
              aria-label={`Delete conversation ${c.title ?? 'Untitled'}`}
              disabled={del.isPending}
              onClick={() => del.mutate(c.id, { onSuccess: () => onDeleted(c.id) })}
              className="rounded px-1.5 text-gray-500 hover:bg-red-50 hover:text-red-700"
            >
              ×
            </button>
          </li>
        ))}
      </ul>
    </div>
  )
}
