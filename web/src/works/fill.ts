import { bookDetails, type Entry } from '../entries/types'
import type { BookFill } from './api'

/** Fields of a book that someone with an entry on it may fill while empty (OEU-10). */
export function missingBookFields(entry: Entry): (keyof BookFill)[] {
  const book = bookDetails(entry.work)
  if (!book) return []
  return (['publisher', 'collection', 'kind'] as const).filter((name) => !book[name])
}
