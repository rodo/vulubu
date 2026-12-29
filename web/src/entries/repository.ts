import { unwrap, type ApiClient } from '../api/client'
import {
  applyChanges,
  clearEntries,
  openEntriesDB,
  readCursor,
  readEntries,
  saveCursor,
  type EntriesDB,
} from './db'
import type { Entry, EntryWrite, Work } from './types'

export interface EntriesState {
  /** null until the local cache has been read. */
  entries: Entry[] | null
  syncing: boolean
  /** A sync has ended (well or not) since the start: "not found" and "empty" can be told. */
  synced: boolean
  /** Error of the last sync; the cached entries stay shown. */
  error: unknown
}

/**
 * My entries: read from IndexedDB first, then brought up to date with
 * `entries/?since=` and `&after=` (FIC-6, as the Android worker does).
 * Writes go straight to the API (online only in v1), then into the cache.
 */
export class EntriesRepository {
  private state: EntriesState = { entries: null, syncing: false, synced: false, error: null }
  private listeners = new Set<() => void>()
  private db: Promise<EntriesDB> | null = null
  private running: Promise<void> | null = null
  private lastSync = 0
  // Bumped by clear(): a sync started for the previous account drops its results.
  private generation = 0

  constructor(
    readonly client: ApiClient,
    private readonly open: () => Promise<EntriesDB> = openEntriesDB,
  ) {}

  getState = (): EntriesState => this.state

  subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener)
    return () => this.listeners.delete(listener)
  }

  private set(patch: Partial<EntriesState>) {
    this.state = { ...this.state, ...patch }
    this.listeners.forEach((listener) => listener())
  }

  private database(): Promise<EntriesDB> {
    this.db ??= this.open()
    return this.db
  }

  /** Shows the cache, then syncs. Called when "My entries" opens. */
  async start(): Promise<void> {
    if (this.state.entries === null) {
      const generation = this.generation
      const entries = await readEntries(await this.database())
      if (generation === this.generation && this.state.entries === null) this.set({ entries })
    }
    await this.sync()
  }

  /** On focus: not more often than every `minInterval` ms. */
  syncIfStale(minInterval = 15_000): Promise<void> {
    return Date.now() - this.lastSync < minInterval ? Promise.resolve() : this.sync()
  }

  /** One sync at a time; callers during a sync wait for it. */
  sync(): Promise<void> {
    this.running ??= this.pull().finally(() => {
      this.running = null
    })
    return this.running
  }

  private async pull(): Promise<void> {
    const generation = this.generation
    const db = await this.database()
    this.set({ syncing: true })
    try {
      const since = await readCursor(db)
      let after: string | null = null
      let cursor: string | null = since
      do {
        const query: { since?: string; after?: string } = after ? { after } : since ? { since } : {}
        const page = unwrap(await this.client.GET('/entries/', { params: { query } }))
        if (generation !== this.generation) return
        await applyChanges(db, page.results)
        cursor = page.cursor ?? cursor
        after = page.next
      } while (after)
      // Saved last: an interrupted sync starts again from the previous cursor.
      await saveCursor(db, cursor)
      if (generation !== this.generation) return
      this.lastSync = Date.now()
      this.set({ entries: await readEntries(db), error: null })
    } catch (error) {
      if (generation === this.generation) this.set({ error })
    } finally {
      if (generation === this.generation) this.set({ syncing: false, synced: true })
    }
  }

  /** PUT entries/{id}/: creates or replaces (idempotent). Throws ApiError on a 400. */
  async save(id: string, body: EntryWrite): Promise<Entry> {
    const entry = unwrap(
      await this.client.PUT('/entries/{id}/', { params: { path: { id } }, body }),
    )
    await applyChanges(await this.database(), [entry])
    this.replace(entry)
    return entry
  }

  /** DELETE entries/{id}/ (soft delete on the server). */
  async remove(id: string): Promise<void> {
    const result = await this.client.DELETE('/entries/{id}/', { params: { path: { id } } })
    // Already gone (another device): the same outcome for the user.
    if (result.response.status !== 404) unwrap(result)
    const db = await this.database()
    const tx = db.transaction('entries', 'readwrite')
    await Promise.all([tx.store.delete(id), tx.done])
    if (this.state.entries) {
      this.set({ entries: this.state.entries.filter((entry) => entry.id !== id) })
    }
  }

  /** A work changed on the server (OEU-10): my entries on it carry the new version. */
  async updateWork(work: Work): Promise<void> {
    const db = await this.database()
    const changed = (await readEntries(db))
      .filter((entry) => entry.work.id === work.id)
      .map((entry) => ({ ...entry, work }))
    await applyChanges(db, changed)
    if (this.state.entries) {
      this.set({
        entries: this.state.entries.map((entry) =>
          entry.work.id === work.id ? { ...entry, work } : entry,
        ),
      })
    }
  }

  private replace(entry: Entry) {
    // Not read yet: start() reads it from IndexedDB, where it already is.
    if (!this.state.entries) return
    const others = this.state.entries.filter((item) => item.id !== entry.id)
    this.set({ entries: [entry, ...others] })
  }

  /** Logout: forgets every entry, in memory and in IndexedDB. */
  async clear(): Promise<void> {
    this.generation++
    this.lastSync = 0
    this.state = { entries: null, syncing: false, synced: false, error: null }
    this.listeners.forEach((listener) => listener())
    await clearEntries(await this.database())
  }
}
