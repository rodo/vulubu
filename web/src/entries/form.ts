import { todayIso } from '../dates'
import { hasViewings, type StreamingPlatform } from '../viewings/platforms'
import {
  mediaOf,
  type BookFormat,
  type Entry,
  type EntryStatus,
  type EntryWrite,
  type LanguageVersion,
  type Medium,
  type Visibility,
  type Work,
} from './types'

/** What the entry form edits (FIC-1 to 7); '' is "not set" for the selects and the date. */
export interface EntryFormValues {
  status: EntryStatus
  finished_on: string
  rating_objective: number | null
  rating_personal: number | null
  review: string
  shared_note: string
  quote: string
  tags: string[]
  visibility: Visibility
  book_format: BookFormat | ''
  medium: Medium | ''
  language_version: LanguageVersion | ''
  seasons_watched: number[]
  /** The performance of a show I saw (issue #107); '' for none. */
  performance_id: string
  /**
   * Issue #139: with the streaming medium, the platform of a new viewing added on save; not a
   * field of the entry, so empty each time the form opens. Another medium clears it.
   */
  platform: StreamingPlatform | ''
}

export const LIMITS = { review: 5000, shared_note: 5000, quote: 500 } as const

/** A new entry (FIC-1): planned, no date, not rated, visibility of the profile. */
export function newEntryValues(visibility: Visibility = 'private'): EntryFormValues {
  return {
    status: 'planned',
    finished_on: '',
    rating_objective: null,
    rating_personal: null,
    review: '',
    shared_note: '',
    quote: '',
    tags: [],
    visibility,
    book_format: '',
    medium: '',
    language_version: '',
    seasons_watched: [],
    performance_id: '',
    platform: '',
  }
}

export function valuesOf(entry: Entry): EntryFormValues {
  return {
    status: entry.status ?? 'planned',
    finished_on: entry.finished_on ?? '',
    rating_objective: entry.rating_objective ?? null,
    rating_personal: entry.rating_personal ?? null,
    review: entry.review ?? '',
    shared_note: entry.shared_note ?? '',
    quote: entry.quote ?? '',
    tags: [...entry.tags],
    visibility: entry.visibility ?? 'private',
    book_format: entry.book_format || '',
    medium: entry.medium || '',
    language_version: entry.language_version || '',
    seasons_watched: [...(entry.seasons_watched ?? [])],
    performance_id: entry.performance_id ?? '',
    platform: '',
  }
}

export type FormErrors = Partial<Record<keyof EntryFormValues, string>>

/** Checks done before sending; the server checks again and its 400 is shown the same way. */
export function validate(values: EntryFormValues, today = todayIso()): FormErrors {
  const errors: FormErrors = {}
  if (values.status !== 'planned' && values.finished_on && values.finished_on > today) {
    errors.finished_on = 'future'
  }
  for (const name of ['review', 'shared_note', 'quote'] as const) {
    if (values[name].length > LIMITS[name]) errors[name] = 'tooLong'
  }
  return errors
}

/**
 * The PUT body. A planned entry has no end date; the fields of other types are left out;
 * what the form does not edit (personal ranking) is sent back unchanged,
 * since PUT replaces the entry.
 */
export function toWrite(values: EntryFormValues, work: Work, previous?: Entry): EntryWrite {
  const body: EntryWrite = {
    work_id: work.id,
    status: values.status,
    finished_on: values.status === 'planned' || !values.finished_on ? null : values.finished_on,
    rating_objective: values.rating_objective,
    rating_personal: values.rating_personal,
    review: values.review,
    shared_note: values.shared_note,
    quote: values.quote,
    visibility: values.visibility,
    tags: values.tags,
  }
  if (previous?.top_rank != null) body.top_rank = previous.top_rank
  if (work.type === 'book') body.book_format = values.book_format || null
  if (work.type === 'film' || work.type === 'series') {
    body.medium = values.medium && mediaOf(work.type).includes(values.medium) ? values.medium : null
    body.language_version = values.language_version || null
  }
  if (work.type === 'show') {
    const known = work.performances.some((p) => p.id === values.performance_id)
    body.performance_id = known ? values.performance_id : null
  }
  if (work.type === 'series') {
    body.seasons_watched = values.seasons_watched.length
      ? [...new Set(values.seasons_watched)].sort((a, b) => a - b)
      : null
  }
  return body
}

/** Issue #139: the platform of the viewing to add with this save, if any. */
export function viewingOf(values: EntryFormValues, work: Work): StreamingPlatform | null {
  return hasViewings(work.type) && values.medium === 'streaming' && values.platform
    ? values.platform
    : null
}
