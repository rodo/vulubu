import type { components } from '../api/schema'

export type Entry = components['schemas']['Entry']
export type EntryWrite = components['schemas']['EntryWrite']
export type Work = components['schemas']['Work']
export type WorkType = components['schemas']['WorkTypeEnum']
export type EntryStatus = components['schemas']['EntryStatusEnum']
export type Visibility = components['schemas']['VisibilityEnum']
export type BookFormat = components['schemas']['BookFormatEnum']
export type Medium = components['schemas']['MediumEnum']
export type LanguageVersion = components['schemas']['LanguageVersionEnum']

export const STATUSES: readonly EntryStatus[] = ['planned', 'in_progress', 'finished', 'abandoned']
export const VISIBILITIES: readonly Visibility[] = ['private', 'followers', 'public']
export const BOOK_FORMATS: readonly BookFormat[] = ['paper', 'ebook', 'audio']
export const LANGUAGE_VERSIONS: readonly LanguageVersion[] = ['vo', 'vf', 'vost']

/** Media of a type: only films are seen at the cinema (server rule). */
export function mediaOf(type: WorkType): readonly Medium[] {
  if (type === 'film') return ['cinema', 'tv', 'streaming', 'physical']
  if (type === 'series') return ['tv', 'streaming', 'physical']
  return []
}

/** Forms of a book (issue #24), in the order of the filter. */
export const BOOK_KINDS = [
  'novel',
  'short_stories',
  'novella',
  'poetry',
  'theatre',
  'tale',
  'comic',
  'manga',
  'essay',
  'biography',
  'memoir',
  'narrative',
  'diary_letters',
  'reference',
  'practical',
  'other',
] as const
export type BookKind = (typeof BOOK_KINDS)[number]

// `Work.details` is untyped in the schema (one serializer per type): the fields the web app reads.
export interface BookDetails {
  isbn13?: string | null
  isbn10?: string | null
  authors?: string[]
  translators?: string[]
  publisher?: string | null
  collection?: string | null
  page_count?: number | null
  kind?: BookKind | null
}

export interface FilmDetails {
  directors?: string[]
  runtime_minutes?: number | null
}

export interface SeriesDetails {
  creators?: string[]
  network?: string | null
  first_year?: number | null
  last_year?: number | null
  season_count?: number | null
}

export interface VideoDetails {
  platform?: string | null
  url?: string | null
  channel?: string | null
  duration_seconds?: number | null
}

export function bookDetails(work: Work): BookDetails | null {
  return work.type === 'book' ? (work.details as BookDetails) : null
}

export function seriesDetails(work: Work): SeriesDetails | null {
  return work.type === 'series' ? (work.details as SeriesDetails) : null
}

export function videoDetails(work: Work): VideoDetails | null {
  return work.type === 'video' ? (work.details as VideoDetails) : null
}
