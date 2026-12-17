import { useQuery } from '@tanstack/react-query'
import { getUsage } from '../api/client'

function Meter({ label, used, limit }: { label: string; used: number; limit: number }) {
  const pct = limit > 0 ? Math.min(100, Math.round((used / limit) * 100)) : 0
  return (
    <div>
      <div className="mb-1 flex justify-between text-sm">
        <span>{label}</span>
        <span>
          {used.toLocaleString()} / {limit > 0 ? limit.toLocaleString() : 'no limit'}
        </span>
      </div>
      <div
        className="h-2 rounded bg-gray-200"
        role="progressbar"
        aria-label={label}
        aria-valuenow={limit > 0 ? pct : undefined}
        aria-valuemin={0}
        aria-valuemax={100}
      >
        <div className={`h-2 rounded ${pct >= 90 ? 'bg-red-500' : 'bg-blue-600'}`} style={{ width: `${pct}%` }} />
      </div>
    </div>
  )
}

export default function UsagePage() {
  const { data, error, isLoading } = useQuery({ queryKey: ['usage'], queryFn: ({ signal }) => getUsage(signal) })
  if (isLoading) return <p className="text-gray-500">Loading…</p>
  if (error || !data) return <p role="alert" className="text-red-700">Could not load usage.</p>
  const { limits, today, repoCount, daily } = data
  return (
    <section className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold">Usage</h1>
        <p className="text-gray-600">Days are UTC; today&apos;s limits reset at 00:00 UTC.</p>
      </div>
      <div className="space-y-3 rounded border bg-white p-4">
        <Meter label="Questions today" used={today.questions} limit={limits.maxQuestionsPerDay} />
        <Meter label="Tokens today" used={today.inputTokens + today.outputTokens} limit={limits.maxTokensPerDay} />
        <Meter label="Repositories" used={repoCount} limit={limits.maxReposPerUser} />
      </div>
      <table className="w-full border bg-white text-sm">
        <thead className="bg-gray-100 text-left">
          <tr>
            <th className="p-2">Day</th>
            <th className="p-2">Questions</th>
            <th className="p-2">Input tokens</th>
            <th className="p-2">Output tokens</th>
            <th className="p-2">Cost (USD)</th>
          </tr>
        </thead>
        <tbody>
          {daily.length === 0 && (
            <tr>
              <td className="p-2 text-gray-500" colSpan={5}>
                No questions asked yet.
              </td>
            </tr>
          )}
          {daily.map((d) => (
            <tr key={d.day} className="border-t">
              <td className="p-2">{d.day}</td>
              <td className="p-2">{d.questions}</td>
              <td className="p-2">{d.inputTokens.toLocaleString()}</td>
              <td className="p-2">{d.outputTokens.toLocaleString()}</td>
              <td className="p-2">{d.costUsd > 0 ? `$${d.costUsd.toFixed(4)}` : '—'}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="text-xs text-gray-500">Cost is shown only for models with a price set in the server config; local models are free.</p>
    </section>
  )
}
