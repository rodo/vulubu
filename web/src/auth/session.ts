import { ApiError, unwrap, type ApiClient, type AuthHooks } from '../api/client'

/** localStorage key of the refresh token: the session survives closing the
 *  browser, as on Android (docs/pwa.md § 6, decision 3). */
export const REFRESH_KEY = 'vulubu.refresh'
const LOCK_NAME = 'vulubu.refresh'
/** Refresh a little before the access token (15 min) expires. */
const EXPIRY_MARGIN_MS = 30_000

export type AuthStatus = 'anonymous' | 'authenticated'

export type GoogleSignInResult = { created: boolean }

/** Seconds since the epoch at which a JWT expires, or null if unreadable. */
export function tokenExpiry(token: string): number | null {
  try {
    const payload = token.split('.')[1]
    if (!payload) return null
    const json = atob(payload.replace(/-/g, '+').replace(/_/g, '/'))
    const exp = (JSON.parse(json) as { exp?: unknown }).exp
    return typeof exp === 'number' ? exp : null
  } catch {
    return null
  }
}

/** Runs `task` while holding a lock shared by every tab of the web app, so that a
 *  refresh token (rotated and blacklisted on use) is never used twice. */
async function withTabLock<T>(task: () => Promise<T>): Promise<T> {
  const locks = typeof navigator !== 'undefined' ? navigator.locks : undefined
  if (!locks) return task()
  return locks.request(LOCK_NAME, task)
}

/**
 * The user's session: tokens, login, logout, refresh.
 *
 * - access token in memory only, refresh token in localStorage;
 * - one refresh at a time, in the tab (shared promise) and across tabs (Web Locks);
 * - a refused refresh token logs out; a network error does not;
 * - logging in or out in another tab is followed here (storage event).
 */
export class AuthSession implements AuthHooks {
  private access: string | null = null
  private pending: Promise<boolean> | null = null
  private readonly listeners = new Set<() => void>()
  private status: AuthStatus

  constructor(
    private readonly client: ApiClient,
    private readonly storage: Storage = localStorage,
  ) {
    this.status = this.storedRefresh() ? 'authenticated' : 'anonymous'
    if (typeof window !== 'undefined') window.addEventListener('storage', this.onStorage)
  }

  dispose(): void {
    if (typeof window !== 'undefined') window.removeEventListener('storage', this.onStorage)
  }

  // ── State (useSyncExternalStore) ──────────────────────────────────────

  getStatus = (): AuthStatus => this.status

  subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener)
    return () => this.listeners.delete(listener)
  }

  private setStatus(status: AuthStatus): void {
    if (status === this.status) return
    this.status = status
    for (const listener of this.listeners) listener()
  }

  // ── Tokens ────────────────────────────────────────────────────────────

  private storedRefresh(): string | null {
    return this.storage.getItem(REFRESH_KEY)
  }

  private keep(access: string, refresh: string): void {
    this.access = access
    this.storage.setItem(REFRESH_KEY, refresh)
    this.setStatus('authenticated')
  }

  private forget(): void {
    this.access = null
    this.storage.removeItem(REFRESH_KEY)
    this.setStatus('anonymous')
  }

  private onStorage = (event: StorageEvent): void => {
    if (event.key !== REFRESH_KEY && event.key !== null) return
    // Another tab logged in, rotated the token or logged out: our access token
    // may belong to another account, and is cheap to get again.
    this.access = null
    this.setStatus(this.storedRefresh() ? 'authenticated' : 'anonymous')
  }

  async accessToken(): Promise<string | null> {
    if (this.status !== 'authenticated') return null
    if (this.access && !this.expiresSoon(this.access)) return this.access
    return (await this.refresh()) ? this.access : null
  }

  private expiresSoon(token: string): boolean {
    const exp = tokenExpiry(token)
    return exp !== null && exp * 1000 - Date.now() < EXPIRY_MARGIN_MS
  }

  refresh(): Promise<boolean> {
    this.pending ??= this.refreshOnce().finally(() => {
      this.pending = null
    })
    return this.pending
  }

  private refreshOnce(): Promise<boolean> {
    return withTabLock(async () => {
      // Read inside the lock: another tab may have rotated it while we waited.
      const refresh = this.storedRefresh()
      if (!refresh) {
        this.forget()
        return false
      }
      let result
      try {
        // `access` is read-only in TokenRefresh, but openapi-typescript keeps it in the body type.
        const body = { refresh } as { refresh: string; access: string }
        result = await this.client.POST('/auth/token/refresh/', { body })
      } catch {
        return false // offline: keep the session, try again later
      }
      if (result.response.ok && result.data) {
        // With rotation, the answer carries the next refresh token.
        this.keep(result.data.access, result.data.refresh || refresh)
        return true
      }
      if (result.response.status === 401) this.forget() // refused: logged out
      return false
    })
  }

  // ── Actions ───────────────────────────────────────────────────────────

  async signIn(email: string, password: string): Promise<void> {
    const tokens = unwrap(await this.client.POST('/auth/token/', { body: { email, password } }))
    this.keep(tokens.access, tokens.refresh)
  }

  async signInWithGoogle(
    idToken: string,
    language: string,
    pseudo?: string,
  ): Promise<GoogleSignInResult> {
    const body = {
      id_token: idToken,
      language: language as 'en' | 'fr',
      ...(pseudo ? { pseudo } : {}),
    }
    const tokens = unwrap(await this.client.POST('/auth/google/', { body }))
    this.keep(tokens.access, tokens.refresh)
    return { created: tokens.created }
  }

  /** Logs out on the server (refresh token blacklisted) and forgets the tokens,
   *  even when the server cannot be reached. */
  async signOut(): Promise<void> {
    const refresh = this.storedRefresh()
    this.forget()
    if (!refresh) return
    try {
      await this.client.POST('/auth/logout/', { body: { refresh } })
    } catch {
      // offline: the token expires on its own
    }
  }
}

export function isApiError(error: unknown, code?: string): error is ApiError {
  return error instanceof ApiError && (code === undefined || error.code === code)
}
