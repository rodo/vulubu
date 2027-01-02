import { openEntriesDB } from '../entries/db'
import type { Entry, Work, WorkType } from '../entries/types'

let counter = 0

/** A fresh IndexedDB per test (fake-indexeddb in memory). */
export function freshDB() {
  const name = `test-${++counter}`
  return () => openEntriesDB(name)
}

export function makeWork(patch: Partial<Work> & { type?: WorkType } = {}): Work {
  const type = patch.type ?? 'book'
  return {
    id: `work-${++counter}`,
    type,
    title: 'Les Misérables',
    original_title: null,
    year: 1862,
    original_language: 'fr',
    genres: [],
    synopsis: '',
    source: 'manual',
    people: ['Victor Hugo'],
    details: {},
    performances: [],
    attribution: null,
    artwork: { status: 'none', url: null, thumbnail_url: null },
    created_at: '2026-01-01T10:00:00Z',
    updated_at: '2026-01-01T10:00:00Z',
    ...patch,
  } as Work
}

export function makeEntry(patch: Partial<Entry> = {}, work: Work = makeWork()): Entry {
  const id = patch.id ?? crypto.randomUUID()
  return {
    id,
    work,
    work_type: work.type,
    finished_on: null,
    status: 'planned',
    rating_objective: null,
    rating_personal: null,
    review: '',
    shared_note: '',
    quote: '',
    visibility: 'private',
    book_format: null,
    medium: null,
    language_version: null,
    seasons_watched: null,
    performance_id: null,
    latest_viewing: null,
    top_rank: null,
    tags: [],
    loans: [],
    created_at: '2026-12-01T10:00:00Z',
    updated_at: '2026-12-01T10:00:00Z',
    deleted: false,
    deleted_at: null,
    ...patch,
  } as Entry
}
