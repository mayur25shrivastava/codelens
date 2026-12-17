import { FormEvent, useState } from 'react'
import { ApiError } from '../api/client'
import { useSubmitRepo } from '../hooks/useRepos'

export default function SubmitRepoForm() {
  const [url, setUrl] = useState('')
  const submit = useSubmitRepo()

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    if (!url.trim() || submit.isPending) return
    submit.mutate(url.trim(), { onSuccess: () => setUrl('') })
  }

  const error = submit.error instanceof ApiError ? submit.error.message : submit.error ? 'Something went wrong.' : null

  return (
    <form onSubmit={onSubmit} className="space-y-2">
      <label htmlFor="repo-url" className="block text-sm font-medium">
        Public GitHub repository URL
      </label>
      <div className="flex gap-2">
        <input
          id="repo-url"
          value={url}
          onChange={(e) => setUrl(e.target.value)}
          placeholder="https://github.com/owner/repo"
          className="flex-1 rounded border border-gray-300 px-3 py-2"
          disabled={submit.isPending}
        />
        <button
          type="submit"
          disabled={submit.isPending || !url.trim()}
          className="rounded bg-blue-600 px-4 py-2 text-white disabled:opacity-50"
        >
          {submit.isPending ? 'Queuing...' : 'Index repository'}
        </button>
      </div>
      {submit.isSuccess && (
        <p role="status" className="text-sm text-gray-600">
          Queued. Progress appears in the list below; you can leave this page while it indexes.
        </p>
      )}
      {error && (
        <p role="alert" className="text-sm text-red-700">
          {error}
        </p>
      )}
    </form>
  )
}
