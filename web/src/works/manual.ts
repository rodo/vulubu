import type { BookKind } from '../entries/types'
import type { AddableType, ManualWorkBody } from './api'
import { toIsbn13 } from './isbn'

export type ManualType = Exclude<AddableType, 'video' | 'show'>

/** OEU-4: a work typed by hand, with the fields of its type (as ManualWorkScreen.kt). */
export interface ManualValues {
  title: string
  original_title: string
  year: string
  /** Comma separated. */
  people: string
  isbn: string
  publisher: string
  collection: string
  kind: BookKind | ''
  /** Pages of a book, minutes of a film, seasons of a series. */
  number: string
}

export const MANUAL_LIMITS = { title: 500, original_title: 500, publisher: 200, collection: 200 }

export function emptyManual(patch: Partial<ManualValues> = {}): ManualValues {
  return {
    title: '',
    original_title: '',
    year: '',
    people: '',
    isbn: '',
    publisher: '',
    collection: '',
    kind: '',
    number: '',
    ...patch,
  }
}

export type ManualError = 'required' | 'year' | 'isbn' | 'number' | 'tooLong'
export type ManualErrors = Partial<Record<keyof ManualValues, ManualError>>

export function validateManual(
  type: ManualType,
  values: ManualValues,
  thisYear = new Date().getFullYear(),
): ManualErrors {
  const errors: ManualErrors = {}
  if (!values.title.trim()) errors.title = 'required'
  for (const name of ['title', 'original_title', 'publisher', 'collection'] as const) {
    if (values[name].trim().length > MANUAL_LIMITS[name]) errors[name] = 'tooLong'
  }
  if (values.year.trim()) {
    const year = Number(values.year)
    if (!Number.isInteger(year) || year < 1000 || year > thisYear + 5) errors.year = 'year'
  }
  if (type === 'book' && values.isbn.trim() && !toIsbn13(values.isbn)) errors.isbn = 'isbn'
  if (values.number.trim()) {
    const number = Number(values.number)
    if (!Number.isInteger(number) || number <= 0) errors.number = 'number'
  }
  return errors
}

const PEOPLE_FIELD: Record<ManualType, string> = {
  book: 'authors',
  film: 'directors',
  series: 'creators',
}

const NUMBER_FIELD: Record<ManualType, string> = {
  book: 'page_count',
  film: 'runtime_minutes',
  series: 'season_count',
}

/** The POST works/ body; empty fields are left out. */
export function toManualBody(type: ManualType, values: ManualValues): ManualWorkBody {
  const details: Record<string, unknown> = {}
  const people = values.people
    .split(',')
    .map((name) => name.trim())
    .filter(Boolean)
  if (people.length) details[PEOPLE_FIELD[type]] = people
  if (values.number.trim()) details[NUMBER_FIELD[type]] = Number(values.number)
  if (type === 'book') {
    const isbn = toIsbn13(values.isbn)
    if (isbn) details.isbn13 = isbn
    if (values.publisher.trim()) details.publisher = values.publisher.trim()
    if (values.collection.trim()) details.collection = values.collection.trim()
    if (values.kind) details.kind = values.kind
  }
  // For a series the form says "first year"; it is sent as the work's year, as on Android.
  const year = values.year.trim() ? Number(values.year) : undefined
  const body: ManualWorkBody = { type, title: values.title.trim(), details }
  const original = values.original_title.trim()
  if (original && original !== body.title) body.original_title = original
  if (year) body.year = year
  return body
}

/** The per-field messages of a 400 on POST works/: those of `details` are flattened. */
export function manualServerErrors(errors: unknown): Record<string, string> {
  const result: Record<string, string> = {}
  if (typeof errors !== 'object' || errors === null) return result
  const first = (value: unknown) => (Array.isArray(value) ? value[0] : value)
  for (const [name, value] of Object.entries(errors)) {
    if (name === 'details' && typeof value === 'object' && value && !Array.isArray(value)) {
      for (const [field, messages] of Object.entries(value)) {
        const text = first(messages)
        if (typeof text === 'string') result[field] = text
      }
    } else {
      const text = first(value)
      if (typeof text === 'string') result[name] = text
    }
  }
  return result
}

/** Which form field shows a server error on a details field. */
export function manualFieldOf(type: ManualType, field: string): keyof ManualValues | null {
  if (field === 'title' || field === 'original_title' || field === 'year') return field
  if (field === PEOPLE_FIELD[type]) return 'people'
  if (field === NUMBER_FIELD[type]) return 'number'
  if (field === 'first_year') return 'year'
  if (field === 'isbn13' || field === 'isbn10') return 'isbn'
  if (field === 'publisher' || field === 'collection' || field === 'kind') return field
  return null
}
