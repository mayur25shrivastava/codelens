import { Link, Outlet, useNavigate } from 'react-router-dom'
import { useAuth } from '../auth/AuthContext'
import HealthBadge from './HealthBadge'

export default function Layout() {
  const { user, logout } = useAuth()
  const navigate = useNavigate()
  return (
    <div className="min-h-screen bg-gray-50 text-gray-900">
      <header className="flex items-center justify-between border-b bg-white px-6 py-3">
        <Link to="/" className="text-lg font-semibold">
          CodeLens
        </Link>
        <div className="flex items-center gap-4 text-sm">
          {user && (
            <>
              <Link to="/usage" className="text-blue-700 hover:underline">
                Usage
              </Link>
              <span className="text-gray-600">{user.email}</span>
              {user.authMode === 'jwt' && (
                <button
                  type="button"
                  className="text-blue-700 hover:underline"
                  onClick={() => void logout().then(() => navigate('/login'))}
                >
                  Sign out
                </button>
              )}
            </>
          )}
          <HealthBadge />
        </div>
      </header>
      <main className="mx-auto max-w-5xl p-6">
        <Outlet />
      </main>
    </div>
  )
}
