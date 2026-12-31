import { bookDetails, type BookKind, type Entry, type EntryStatus, type WorkType } from './types'
import { BOOK_KINDS } from './types'
import { SUPPORTED_WORK_TYPES, type SupportedWorkType } from '../api/types'

export type EntrySort = 'date' | 'rating_objective' | 'rating_personal' | 'title' | 'person'
export const SORTS: readonly EntrySort[] = [
  'date',
  'rating_objective',
  'rating_personal',
  'title',
  'person',
]

/** CLA-1 and CLA-2: pressed types, sort and filters of "My entries", applied locally
 *  (same rules as android/…/ui/entries/EntryQuery.kt). `types` is never empty (issue #96):
 *  all of them is the old "All". */
export interface EntryQuery {
  types: readonly WorkType[]
  sort: EntrySort
  status: EntryStatus | null
  year: number | null
  tag: string | null
  minObjective: number
  minPersonal: number
  bookKind: BookKind | null
}

export const ALL_TYPES: readonly SupportedWorkType[] = SUPPORTED_WORK_TYPES

export const DEFAULT_QUERY: EntryQuery = {
  types: ALL_TYPES,
  sort: 'date',
  status: null,
  year: null,
  tag: null,
  minObjective: 0,
  minPersonal: 0,
  bookKind: null,
}

/** The only type pressed, or null when several are: the status labels follow it. */
export function singleType(query: EntryQuery): WorkType | null {
  return query.types.length === 1 ? (query.types[0] ?? null) : null
}

/** Issue #24: the book form filter is offered as soon as Books is pressed. */
export function showsBooks(query: EntryQuery): boolean {
  return query.types.includes('book')
}

/** The pressed types in the buttons' order; a form filter goes with the books. */
function withTypes(query: EntryQuery, next: readonly WorkType[]): EntryQuery {
  const types = ALL_TYPES.filter((type) => next.includes(type))
  return { ...query, types, bookKind: types.includes('book') ? query.bookKind : null }
}

/** Issue #96, a click: pressed ↔ released, except the last pressed type. */
export function toggleType(query: EntryQuery, type: WorkType): EntryQuery {
  if (!query.types.includes(type)) return withTypes(query, [...query.types, type])
  if (query.types.length === 1) return query
  return withTypes(
    query,
    query.types.filter((pressed) => pressed !== type),
  )
}

/** A long press: this type alone, or all of them again when it is already alone. */
export function onlyType(query: EntryQuery, type: WorkType): EntryQuery {
  const alone = query.types.length === 1 && query.types[0] === type
  return withTypes(query, alone ? ALL_TYPES : [type])
}

const TYPES_KEY = 'vulubu.entryTypes'

/** The pressed types kept in this browser (not on the server): all of them the first time. */
export function loadTypes(storage: Storage = localStorage): readonly WorkType[] {
  const stored = (storage.getItem(TYPES_KEY) ?? '').split(',')
  const types = ALL_TYPES.filter((type) => stored.includes(type))
  return types.length > 0 ? types : ALL_TYPES
}

export function saveTypes(types: readonly WorkType[], storage: Storage = localStorage): void {
  storage.setItem(TYPES_KEY, types.join(','))
}

/** Filters set besides the type buttons and the quick status filter. */
export function filterCount(query: EntryQuery): number {
  return [
    query.year !== null,
    query.tag !== null,
    query.minObjective > 0,
    query.minPersonal > 0,
    query.bookKind !== null,
  ].filter(Boolean).length
}

/** End date, or the local creation day for an entry without one (ISO, sorts as text). */
export function sortDate(entry: Entry): string {
  if (entry.finished_on) return entry.finished_on
  const created = new Date(entry.created_at)
  if (Number.isNaN(created.getTime())) return ''
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${created.getFullYear()}-${pad(created.getMonth() + 1)}-${pad(created.getDate())}`
}

export function bookKindOf(entry: Entry): BookKind | null {
  const kind = bookDetails(entry.work)?.kind
  return kind && (BOOK_KINDS as readonly string[]).includes(kind) ? kind : null
}

function descending(a: number | string, b: number | string): number {
  return a < b ? 1 : a > b ? -1 : 0
}

export function applyQuery(entries: readonly Entry[], query: EntryQuery, locale: string): Entry[] {
  const collator = new Intl.Collator(locale, { sensitivity: 'base' })
  const tag = query.tag?.toLowerCase() ?? null
  const filtered = entries.filter(
    (entry) =>
      !entry.deleted &&
      query.types.includes(entry.work_type) &&
      (query.status === null || entry.status === query.status) &&
      (query.year === null || entry.finished_on?.startsWith(`${query.year}-`) === true) &&
      (tag === null || entry.tags.some((label) => label.toLowerCase() === tag)) &&
      // Not rated is not 0: it only passes when no minimum is asked.
      (query.minObjective === 0 || (entry.rating_objective ?? -1) >= query.minObjective) &&
      (query.minPersonal === 0 || (entry.rating_personal ?? -1) >= query.minPersonal) &&
      (query.bookKind === null || bookKindOf(entry) === query.bookKind),
  )
  // Newest first breaks every tie (CLA-1).
  const byDate = (a: Entry, b: Entry) =>
    descending(sortDate(a), sortDate(b)) || descending(a.created_at, b.created_at)
  const compare: Record<EntrySort, (a: Entry, b: Entry) => number> = {
    date: byDate,
    // Not rated after every rating, 0 included.
    rating_objective: (a, b) =>
      descending(a.rating_objective ?? -1, b.rating_objective ?? -1) || byDate(a, b),
    rating_personal: (a, b) =>
      descending(a.rating_personal ?? -1, b.rating_personal ?? -1) || byDate(a, b),
    title: (a, b) => collator.compare(a.work.title, b.work.title) || byDate(a, b),
    person: (a, b) => {
      const pa = a.work.people[0]
      const pb = b.work.people[0]
      if (pa === pb) return byDate(a, b)
      if (pa === undefined) return 1 // works without a person last
      if (pb === undefined) return -1
      return collator.compare(pa, pb) || byDate(a, b)
    },
  }
  return [...filtered].sort(compare[query.sort])
}

/** Years of the end dates, newest first, for the year filter. */
export function yearsOf(entries: readonly Entry[]): number[] {
  const years = new Set<number>()
  for (const entry of entries) {
    const year = Number(entry.finished_on?.slice(0, 4))
    if (year) years.add(year)
  }
  return [...years].sort((a, b) => b - a)
}

/** My tags, sorted, one spelling per label (case ignored). */
export function tagsOf(entries: readonly Entry[], locale: string): string[] {
  const tags = new Map<string, string>()
  for (const entry of entries) {
    for (const label of entry.tags)
      if (!tags.has(label.toLowerCase())) tags.set(label.toLowerCase(), label)
  }
  return [...tags.values()].sort(new Intl.Collator(locale, { sensitivity: 'base' }).compare)
}

/** The forms of my books, in the list's order, for the form filter. */
export function bookKindsOf(entries: readonly Entry[]): BookKind[] {
  const found = new Set(entries.map(bookKindOf))
  return BOOK_KINDS.filter((kind) => found.has(kind))
}

/**
 * Issue #146: the pressed types among the kinds of works of my vulubu; all of those when none of
 * the pressed ones is left.
 */
export function withinMine(
  types: readonly WorkType[],
  mine: readonly WorkType[],
): readonly WorkType[] {
  const kept = types.filter((type) => mine.includes(type))
  return kept.length === types.length ? types : kept.length > 0 ? kept : mine
}
