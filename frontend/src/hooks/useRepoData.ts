import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { deleteConversation, getConversation, getFile, getTree, listConversations } from '../api/client'

export function useConversations(repoId: string) {
  return useQuery({ queryKey: ['conversations', repoId], queryFn: ({ signal }) => listConversations(repoId, signal) })
}

/** Always refetched when a conversation is opened, so history shown after a refresh is what the server has. */
export function useConversation(id: string | null) {
  return useQuery({
    queryKey: ['conversation', id],
    queryFn: ({ signal }) => getConversation(id as string, signal),
    enabled: id !== null,
    staleTime: 0,
    gcTime: 0,
  })
}

export function useDeleteConversation(repoId: string) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (id: string) => deleteConversation(id),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['conversations', repoId] }),
  })
}

export function useTree(repoId: string) {
  return useQuery({ queryKey: ['tree', repoId], queryFn: ({ signal }) => getTree(repoId, signal), staleTime: 60_000 })
}

export function useFile(repoId: string, path: string | null) {
  return useQuery({
    queryKey: ['file', repoId, path],
    queryFn: ({ signal }) => getFile(repoId, path as string, signal),
    enabled: path !== null,
    staleTime: 60_000,
  })
}
