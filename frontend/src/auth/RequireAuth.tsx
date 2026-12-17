import { Navigate, Outlet, useLocation } from 'react-router-dom'
import { useAuth } from './AuthContext'

/** Renders the nested routes only for a signed-in user; everyone else is sent to the login page. */
export default function RequireAuth() {
  const { status } = useAuth()
  const location = useLocation()
  if (status === 'loading') return <p className="p-6 text-gray-500">Loading…</p>
  if (status === 'anon') return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />
  return <Outlet />
}
