/** When and how to invite to install the web app (docs/pwa.md § 8). */

const DISMISSED_KEY = 'vulubu.installHint.dismissedAt'
const QUIET_DAYS = 30

export const PLAY_STORE_URL = 'https://play.google.com/store/apps/details?id=org.quiedeville.vulubu'

/** Chrome's install prompt event (not in TypeScript's DOM types). */
export interface BeforeInstallPromptEvent extends Event {
  prompt(): Promise<void>
  readonly userChoice: Promise<{ outcome: 'accepted' | 'dismissed' }>
}

export function isStandalone(): boolean {
  return (
    window.matchMedia?.('(display-mode: standalone)').matches === true ||
    (navigator as Navigator & { standalone?: boolean }).standalone === true
  )
}

/** iPhone and iPad (an iPad says "Macintosh", but has a touch screen). */
export function isIos(): boolean {
  const ua = navigator.userAgent
  return /iPhone|iPad|iPod/.test(ua) || (/Macintosh/.test(ua) && navigator.maxTouchPoints > 1)
}

/** Safari itself: on iOS, other browsers (CriOS, FxiOS, EdgiOS…) cannot always install. */
export function isIosSafari(): boolean {
  return isIos() && !/CriOS|FxiOS|EdgiOS|OPiOS|GSA/.test(navigator.userAgent)
}

export function isAndroid(): boolean {
  return /Android/.test(navigator.userAgent)
}

export function wasDismissedRecently(now = Date.now()): boolean {
  const at = Number(localStorage.getItem(DISMISSED_KEY))
  return Number.isFinite(at) && at > 0 && now - at < QUIET_DAYS * 24 * 60 * 60 * 1000
}

export function rememberDismissal(now = Date.now()): void {
  localStorage.setItem(DISMISSED_KEY, String(now))
}
