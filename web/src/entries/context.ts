import { createContext, useContext, useEffect, useSyncExternalStore } from 'react'
import type { EntriesRepository, EntriesState } from './repository'

export const EntriesContext = createContext<EntriesRepository | null>(null)

export function useEntriesRepository(): EntriesRepository {
  const repository = useContext(EntriesContext)
  if (!repository) throw new Error('useEntriesRepository() outside <EntriesProvider>')
  return repository
}

export function useEntriesState(): EntriesState {
  const repository = useEntriesRepository()
  return useSyncExternalStore(repository.subscribe, repository.getState)
}

/** The API client of the session (the repository's: the tests' mocked one in tests). */
export function useApiClient() {
  return useEntriesRepository().client
}

/** My entries, the cache first, then synced: for screens opened directly (link, reload). */
export function useMyEntries(): EntriesState {
  const repository = useEntriesRepository()
  useEffect(() => {
    void repository.start()
  }, [repository])
  return useEntriesState()
}
