import type { TFunction } from 'i18next'
import { bookDetails, type FilmDetails, type Work } from '../entries/types'

/**
 * SOC-12 (issue #126): the message that shares a work outside vulubu, without status — book:
 * « Title » by Author (Publisher, Year); film: « Title » by Director (Year); others: « Title ».
 * A missing field is left out with its punctuation. Same rules as the Android app
 * (core/…/ShareMessage.kt).
 */
export function shareMessage(work: Work, t: TFunction): string {
  const book = bookDetails(work)
  const film = work.type === 'film' ? (work.details as FilmDetails) : null
  const quoted = t('social.shareWork.quoted', { title: work.title })
  if (!book && !film) return quoted
  const people = (book ? book.authors : film?.directors)?.filter(Boolean) ?? []
  const year = work.year != null ? String(work.year) : null
  const extras = [book?.publisher || null, year].filter(Boolean)
  let message = quoted
  if (people.length > 0) message += ' ' + t('social.shareWork.by', { people: people.join(', ') })
  if (extras.length > 0) message += ` (${extras.join(', ')})`
  return message
}

/** The text to send: the message, then the public link on its own line when there is one. */
export function shareText(message: string, url: string | null): string {
  return url ? `${message}\n${url}` : message
}
