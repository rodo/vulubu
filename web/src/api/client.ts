import createClient, { type Middleware } from 'openapi-fetch'
import { API_BASE_URL } from '../config'
import type { paths } from './schema'
import { SUPPORTED_WORK_TYPES } from './types'

/** Error returned by the API: `{"detail": "...", "code": "...", "errors"?: {...}}`
 *  (specifications.md § 5; `errors` holds the per-field messages of a validation error). */
export class ApiError extends Error {
  readonly status: number
  readonly code: string | null
  readonly body: unknown

  constructor(status: number, body: unknown) {
    const detail = field(body, 'detail')
    super(detail ?? `HTTP ${status}`)
    this.name = 'ApiError'
    this.status = status
    this.code = field(body, 'code')
    this.body = body
  }

  /** First message for each invalid field of a validation error. */
  get fieldErrors(): Record<string, string> {
    const errors = isRecord(this.body) ? this.body.errors : undefined
    if (!isRecord(errors)) return {}
    const result: Record<string, string> = {}
    for (const [name, messages] of Object.entries(errors)) {
      const first = Array.isArray(messages) ? messages[0] : messages
      if (typeof first === 'string') result[name] = first
    }
    return result
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}

function field(body: unknown, name: string): string | null {
  const value = isRecord(body) ? body[name] : undefined
  return typeof value === 'string' ? value : null
}

/** What the client needs from the authentication layer (src/auth). */
export interface AuthHooks {
  /** The access token to send, refreshed first if it is missing or about to expire. */
  accessToken(): Promise<string | null>
  /** Called once on a 401: true if a new access token is available. */
  refresh(): Promise<boolean>
}

const anonymous: AuthHooks = {
  accessToken: async () => null,
  refresh: async () => false,
}

let auth: AuthHooks = anonymous
let language = 'en'

export function setAuthHooks(hooks: AuthHooks | null): void {
  auth = hooks ?? anonymous
}

/** Language of the server's messages (`Accept-Language`), kept in step with the UI. */
export function setApiLanguage(value: string): void {
  language = value
}

/** Authentication routes (`/auth/…`) take no access token, and their 401 means
 *  "wrong credentials" or "refused refresh token", never "access token expired". */
function isAuthRoute(request: Request): boolean {
  return new URL(request.url).pathname.includes('/auth/')
}

const headers: Middleware = {
  async onRequest({ request }) {
    // Without this header the server hides the types an old client cannot show.
    request.headers.set('X-Vulubu-Types', SUPPORTED_WORK_TYPES.join(','))
    request.headers.set('Accept-Language', language)
    if (!isAuthRoute(request)) {
      const token = await auth.accessToken()
      if (token) request.headers.set('Authorization', `Bearer ${token}`)
    }
    return request
  },
}

/** fetch, plus one retry with a new access token when the API answers 401. */
async function fetchWithRefresh(request: Request): Promise<Response> {
  const retry = request.headers.has('Authorization') ? request.clone() : null
  // Look fetch up on each call, so that a fetch installed later (test mocks) is used.
  const response = await globalThis.fetch(request)
  if (response.status !== 401 || retry === null || isAuthRoute(request)) return response
  if (!(await auth.refresh())) return response
  const token = await auth.accessToken()
  if (!token) return response
  retry.headers.set('Authorization', `Bearer ${token}`)
  return globalThis.fetch(retry)
}

export function createApiClient(baseUrl: string = API_BASE_URL) {
  const client = createClient<paths>({ baseUrl, fetch: fetchWithRefresh })
  client.use(headers)
  return client
}

export type ApiClient = ReturnType<typeof createApiClient>

export const api = createApiClient()

/** Returns the data of an openapi-fetch result, or throws an ApiError
 *  (what TanStack Query expects from a query function). */
export function unwrap<T>(result: { data?: T; error?: unknown; response: Response }): T {
  if (result.response.ok) return result.data as T
  throw new ApiError(result.response.status, result.error)
}
