import createClient, { type Middleware } from 'openapi-fetch'
import { API_BASE_URL } from '../config'
import type { paths } from './schema'
import { SUPPORTED_WORK_TYPES } from './types'

/** Error returned by the API: `{"detail": "...", "code": "..."}` (specifications.md § 5). */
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
}

function field(body: unknown, name: string): string | null {
  if (typeof body === 'object' && body !== null && name in body) {
    const value = (body as Record<string, unknown>)[name]
    return typeof value === 'string' ? value : null
  }
  return null
}

/** Supplies the access token; set by the authentication layer (#101). */
export type AccessTokenProvider = () => string | null

let accessToken: AccessTokenProvider = () => null

export function setAccessTokenProvider(provider: AccessTokenProvider): void {
  accessToken = provider
}

const headers: Middleware = {
  onRequest({ request }) {
    // Without this header the server hides the types an old client cannot show.
    request.headers.set('X-Vulubu-Types', SUPPORTED_WORK_TYPES.join(','))
    const token = accessToken()
    if (token) request.headers.set('Authorization', `Bearer ${token}`)
    return request
  },
}

export function createApiClient(baseUrl: string = API_BASE_URL) {
  // Look fetch up on each call rather than when the client is created, so that a
  // fetch installed later (service worker helpers, test mocks) is used.
  const client = createClient<paths>({ baseUrl, fetch: (request) => globalThis.fetch(request) })
  client.use(headers)
  return client
}

export const api = createApiClient()

/** Returns the data of an openapi-fetch result, or throws an ApiError
 *  (what TanStack Query expects from a query function). */
export function unwrap<T>(result: { data?: T; error?: unknown; response: Response }): T {
  if (result.response.ok) return result.data as T
  throw new ApiError(result.response.status, result.error)
}
