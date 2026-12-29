import { createContext, useContext, useSyncExternalStore } from 'react'
import type { AuthSession, AuthStatus } from './session'

export const SessionContext = createContext<AuthSession | null>(null)

export function useSession(): AuthSession {
  const session = useContext(SessionContext)
  if (!session) throw new Error('useSession() outside <AuthProvider>')
  return session
}

export function useAuthStatus(): AuthStatus {
  const session = useSession()
  return useSyncExternalStore(session.subscribe, session.getStatus)
}
