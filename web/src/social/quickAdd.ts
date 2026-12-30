import { newEntryValues, toWrite } from '../entries/form'
import type { Entry, EntryWrite, Visibility, Work } from '../entries/types'

export type QuickStatus = 'planned' | 'finished'

/**
 * SOC-9: the entry created in one gesture, without the form. "Read / seen" has no end date
 * (decisions 16 and 24): it is completed with "Edit".
 */
export function quickAddBody(work: Work, status: QuickStatus, visibility: Visibility): EntryWrite {
  return toWrite({ ...newEntryValues(visibility), status }, work)
}

/** Decision 24: my most recent entry on the work, from my own entries (no API field). */
export function myEntryFor(entries: Entry[] | null, workId: string): Entry | null {
  let mine: Entry | null = null
  for (const entry of entries ?? []) {
    if (entry.work.id !== workId || entry.deleted) continue
    if (!mine || entry.created_at > mine.created_at) mine = entry
  }
  return mine
}
