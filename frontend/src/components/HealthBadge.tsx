import { useHealth } from '../hooks/useHealth'

export default function HealthBadge() {
  const { data, isPending, isError } = useHealth()

  if (isPending) return <span className="text-sm text-gray-500">Checking backend...</span>
  if (isError || !data) {
    return (
      <span role="status" className="rounded bg-red-100 px-2 py-1 text-sm text-red-800">
        Backend unreachable
      </span>
    )
  }
  const up = data.status === 'UP' && data.db === 'UP'
  return (
    <span
      role="status"
      className={`rounded px-2 py-1 text-sm ${up ? 'bg-green-100 text-green-800' : 'bg-yellow-100 text-yellow-800'}`}
    >
      Backend {data.status} · DB {data.db} · v{data.version}
    </span>
  )
}
