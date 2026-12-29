import { openDB, type DBSchema, type IDBPDatabase } from 'idb'
import type { Entry } from './types'

// My entries and their works, kept for reading offline (docs/pwa.md § 7).
// Wiped on logout: nothing of one account is left for the next.

export const DB_NAME = 'vulubu'

interface VulubuDB extends DBSchema {
  entries: { key: string; value: Entry }
  meta: { key: string; value: string }
}

export type EntriesDB = IDBPDatabase<VulubuDB>

const CURSOR = 'entries.cursor'

export function openEntriesDB(name = DB_NAME): Promise<EntriesDB> {
  return openDB<VulubuDB>(name, 1, {
    upgrade(db) {
      db.createObjectStore('entries', { keyPath: 'id' })
      db.createObjectStore('meta')
    },
  })
}

export async function readEntries(db: EntriesDB): Promise<Entry[]> {
  return db.getAll('entries')
}

export async function readCursor(db: EntriesDB): Promise<string | null> {
  return (await db.get('meta', CURSOR)) ?? null
}

/** Applies a page of `entries/`: deleted entries leave the cache, the others replace theirs. */
export async function applyChanges(db: EntriesDB, changes: Entry[]): Promise<void> {
  const tx = db.transaction('entries', 'readwrite')
  await Promise.all([
    ...changes.map((entry) => (entry.deleted ? tx.store.delete(entry.id) : tx.store.put(entry))),
    tx.done,
  ])
}

export async function saveCursor(db: EntriesDB, cursor: string | null): Promise<void> {
  if (cursor) await db.put('meta', cursor, CURSOR)
}

export async function clearEntries(db: EntriesDB): Promise<void> {
  const tx = db.transaction(['entries', 'meta'], 'readwrite')
  await Promise.all([tx.objectStore('entries').clear(), tx.objectStore('meta').clear(), tx.done])
}
