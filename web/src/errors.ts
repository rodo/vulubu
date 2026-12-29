import type { TFunction } from 'i18next'
import { ApiError } from './api/client'

/** Codes of the API that have their own message in the web app; the others show
 *  the server's message (already in the user's language, `Accept-Language`). */
const KNOWN_CODES = [
  'no_active_account',
  'email_not_verified',
  'throttled',
  'google_disabled',
  'invalid_google_token',
  'google_email_not_verified',
  'google_account_mismatch',
  'account_disabled',
] as const

type KnownCode = (typeof KNOWN_CODES)[number]

function isKnown(code: string | null): code is KnownCode {
  return KNOWN_CODES.includes(code as KnownCode)
}

/** A message for any error thrown by an API call. */
export function errorMessage(error: unknown, t: TFunction): string {
  if (error instanceof ApiError) {
    if (isKnown(error.code)) return t(`errors.${error.code}`)
    if (error.status >= 500) return t('errors.server')
    return error.message
  }
  // fetch rejects with a TypeError when the network is down.
  return t('errors.network')
}
