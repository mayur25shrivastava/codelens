import RepoList from '../components/RepoList'
import SubmitRepoForm from '../components/SubmitRepoForm'

export default function HomePage() {
  return (
    <section className="space-y-6">
      <div>
        <h1 className="mb-1 text-2xl font-bold">Ask questions about any GitHub repository</h1>
        <p className="text-gray-600">Index a public repository, then ask about its code. Answers cite file and line ranges.</p>
      </div>
      <SubmitRepoForm />
      <div>
        <h2 className="mb-2 text-lg font-semibold">Your repositories</h2>
        <RepoList />
      </div>
    </section>
  )
}
