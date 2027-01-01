import { openDB, type DBSchema, type IDBPDatabase } from 'idb'
import { SUPPORTED_WORK_TYPES } from '../api/types'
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
// The types announced when the cursor was saved: the server only sends those.
const CURSOR_TYPES = 'entries.cursor.types'
const ANNOUNCED = SUPPORTED_WORK_TYPES.join(',')

export function openEntriesDB(name = DB_NAME): Promise<EntriesDB> {
  return openDB<VulubuDB>(name, 2, {
    async upgrade(db, oldVersion, _newVersion, tx) {
      if (oldVersion < 1) {
        db.createObjectStore('entries', { keyPath: 'id' })
        db.createObjectStore('meta')
      }
      if (oldVersion < 2) {
        // Decision 34: the "followers" level became "friends" on the server, which does not
        // send the entries again (their updated_at is unchanged): rename our copy.
        let cursor = await tx.objectStore('entries').openCursor()
        while (cursor) {
          const entry = cursor.value
          if ((entry.visibility as string) === 'followers')
            await cursor.update({ ...entry, visibility: 'friends' })
          cursor = await cursor.continue()
        }
      }
    },
  })
}

export async function readEntries(db: EntriesDB): Promise<Entry[]> {
  return db.getAll('entries')
}

/**
 * Where the last sync ended; null for a full sync, also once the app announces other types
 * (issue #107: the entries of a new type did not change since the cursor, they would never come).
 */
export async function readCursor(db: EntriesDB, types = ANNOUNCED): Promise<string | null> {
  if ((await db.get('meta', CURSOR_TYPES)) !== types) return null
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

export async function saveCursor(
  db: EntriesDB,
  cursor: string | null,
  types = ANNOUNCED,
): Promise<void> {
  if (!cursor) return
  const tx = db.transaction('meta', 'readwrite')
  await Promise.all([tx.store.put(cursor, CURSOR), tx.store.put(types, CURSOR_TYPES), tx.done])
}

export async function clearEntries(db: EntriesDB): Promise<void> {
  const tx = db.transaction(['entries', 'meta'], 'readwrite')
  await Promise.all([tx.objectStore('entries').clear(), tx.objectStore('meta').clear(), tx.done])
}
