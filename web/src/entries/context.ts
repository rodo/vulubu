import { createContext, useContext, useSyncExternalStore } from 'react'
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
