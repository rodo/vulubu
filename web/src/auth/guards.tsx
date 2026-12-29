import { Navigate, Outlet, useLocation } from 'react-router'
import { useAuthStatus } from './context'
import { safeNext } from './next'

/** Pages for logged-in users: the others are sent to the login page, and come back after. */
export function RequireAuth() {
  const status = useAuthStatus()
  const location = useLocation()
  if (status === 'anonymous') {
    const next = location.pathname + location.search
    return (
      <Navigate to={next === '/' ? '/login' : `/login?next=${encodeURIComponent(next)}`} replace />
    )
  }
  return <Outlet />
}

/** Login and sign-up pages: a logged-in user goes on to the app. */
export function RequireAnonymous() {
  const status = useAuthStatus()
  const location = useLocation()
  if (status === 'authenticated') return <Navigate to={safeNext(location.search)} replace />
  return <Outlet />
}
