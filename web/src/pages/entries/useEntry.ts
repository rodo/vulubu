import { useEffect } from 'react'
import { useEntriesRepository, useEntriesState } from '../../entries/context'
import type { Entry } from '../../entries/types'

/** One of my entries, from the cache; `undefined` while it is not known yet. */
export function useEntry(id: string | undefined): { entry: Entry | null | undefined } {
  const repository = useEntriesRepository()
  const { entries, syncing, synced } = useEntriesState()
  useEffect(() => {
    // Opened directly (link, reload): read the cache, then sync.
    void repository.start()
  }, [repository])
  if (!id || entries === null) return { entry: undefined }
  const entry = entries.find((item) => item.id === id && !item.deleted)
  if (entry) return { entry }
  return { entry: synced && !syncing ? null : undefined }
}
