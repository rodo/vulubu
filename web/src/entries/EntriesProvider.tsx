import { useEffect, useMemo, type ReactNode } from 'react'
import { api } from '../api/client'
import { useSession } from '../auth/context'
import { EntriesContext } from './context'
import { EntriesRepository } from './repository'

/** My entries for the whole app; forgotten on logout (docs/pwa.md § 7). */
export function EntriesProvider({
  children,
  repository: given,
}: {
  children: ReactNode
  repository?: EntriesRepository
}) {
  const repository = useMemo(() => given ?? new EntriesRepository(api), [given])
  const session = useSession()

  useEffect(
    () =>
      session.subscribe(() => {
        if (session.getStatus() === 'anonymous') void repository.clear()
      }),
    [session, repository],
  )

  // Back to the app: bring the entries up to date (iOS has no background sync).
  useEffect(() => {
    const onVisible = () => {
      if (document.visibilityState === 'visible' && session.getStatus() === 'authenticated') {
        void repository.syncIfStale()
      }
    }
    document.addEventListener('visibilitychange', onVisible)
    return () => document.removeEventListener('visibilitychange', onVisible)
  }, [session, repository])

  return <EntriesContext.Provider value={repository}>{children}</EntriesContext.Provider>
}
