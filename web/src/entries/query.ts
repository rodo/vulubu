import { bookDetails, type BookKind, type Entry, type EntryStatus, type WorkType } from './types'
import { BOOK_KINDS } from './types'

export type EntrySort = 'date' | 'rating_objective' | 'rating_personal' | 'title' | 'person'
export const SORTS: readonly EntrySort[] = [
  'date',
  'rating_objective',
  'rating_personal',
  'title',
  'person',
]

/** CLA-1 and CLA-2: type tab, sort and filters of "My entries", applied locally
 *  (same rules as android/…/ui/entries/EntryQuery.kt). */
export interface EntryQuery {
  type: WorkType | null
  sort: EntrySort
  status: EntryStatus | null
  year: number | null
  tag: string | null
  minObjective: number
  minPersonal: number
  bookKind: BookKind | null
}

export const DEFAULT_QUERY: EntryQuery = {
  type: null,
  sort: 'date',
  status: null,
  year: null,
  tag: null,
  minObjective: 0,
  minPersonal: 0,
  bookKind: null,
}

/** Filters set besides the type tab and the quick status filter. */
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
      (query.type === null || entry.work_type === query.type) &&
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
