import { http, HttpResponse } from 'msw'
import { API, server } from '../test/server'
import {
  ApiError,
  createApiClient,
  setApiLanguage,
  setAuthHooks,
  unwrap,
  type AuthHooks,
} from './client'

function hooks(
  tokens: (string | null)[],
  refreshes: boolean[] = [],
): AuthHooks & { refreshCalls: number } {
  const result = {
    refreshCalls: 0,
    accessToken: async () => tokens[Math.min(result.refreshCalls, tokens.length - 1)] ?? null,
    refresh: async () => refreshes[result.refreshCalls++] ?? false,
  }
  return result
}

describe('API client', () => {
  afterEach(() => {
    setAuthHooks(null)
    setApiLanguage('en')
  })

  it('announces the work types it can show and the UI language', async () => {
    let seen: Headers | null = null
    server.use(
      http.get(`${API}/health/`, ({ request }) => {
        seen = request.headers
        return HttpResponse.json({ status: 'ok' })
      }),
    )
    setApiLanguage('fr')
    await createApiClient(API).GET('/health/')
    expect(seen!.get('X-Vulubu-Types')).toBe('book,film,series,video,show')
    expect(seen!.get('Accept-Language')).toBe('fr')
  })

  it('sends the access token when there is one', async () => {
    const seen: (string | null)[] = []
    server.use(
      http.get(`${API}/health/`, ({ request }) => {
        seen.push(request.headers.get('Authorization'))
        return HttpResponse.json({ status: 'ok' })
      }),
    )
    const client = createApiClient(API)
    await client.GET('/health/')
    setAuthHooks(hooks(['abc']))
    await client.GET('/health/')
    expect(seen).toEqual([null, 'Bearer abc'])
  })

  it('never sends the access token to the authentication routes', async () => {
    let authorization: string | null = 'unset'
    server.use(
      http.post(`${API}/auth/token/`, ({ request }) => {
        authorization = request.headers.get('Authorization')
        return HttpResponse.json({ detail: 'No.', code: 'no_active_account' }, { status: 401 })
      }),
    )
    const auth = hooks(['abc'], [true])
    setAuthHooks(auth)
    await createApiClient(API).POST('/auth/token/', { body: { email: 'a@b.c', password: 'x' } })
    expect(authorization).toBeNull()
    expect(auth.refreshCalls).toBe(0) // a 401 there is a wrong password, not an expired token
  })

  it('refreshes once on a 401 and replays the request with the new token', async () => {
    const seen: (string | null)[] = []
    server.use(
      http.post(`${API}/reports/`, async ({ request }) => {
        seen.push(request.headers.get('Authorization'))
        const body = (await request.json()) as { pseudo: string }
        expect(body.pseudo).toBe('bob') // the body survives the replay
        return seen.length === 1
          ? HttpResponse.json({ detail: 'expired', code: 'token_not_valid' }, { status: 401 })
          : HttpResponse.json({}, { status: 201 })
      }),
    )
    const auth = hooks(['old', 'new'], [true])
    setAuthHooks(auth)
    const result = await createApiClient(API).POST('/reports/', {
      body: { pseudo: 'bob', reason: 'spam' } as never,
    })
    expect(result.response.status).toBe(201)
    expect(seen).toEqual(['Bearer old', 'Bearer new'])
    expect(auth.refreshCalls).toBe(1)
  })

  it('gives the 401 back when the refresh fails', async () => {
    let calls = 0
    server.use(
      http.get(`${API}/me/`, () => {
        calls++
        return HttpResponse.json({ detail: 'expired', code: 'token_not_valid' }, { status: 401 })
      }),
    )
    setAuthHooks(hooks(['old'], [false]))
    const result = await createApiClient(API).GET('/me/')
    expect(result.response.status).toBe(401)
    expect(calls).toBe(1)
  })

  it('never sends the Android-only statistics headers', async () => {
    let names: string[] = []
    server.use(
      http.get(`${API}/health/`, ({ request }) => {
        names = [...request.headers.keys()]
        return HttpResponse.json({ status: 'ok' })
      }),
    )
    await createApiClient(API).GET('/health/')
    expect(names).not.toContain('x-vulubu-version')
    expect(names).not.toContain('x-android-sdk')
  })

  it('unwraps data, and turns error bodies into ApiError', async () => {
    server.use(http.get(`${API}/health/`, () => HttpResponse.json({ status: 'ok' })))
    const client = createApiClient(API)
    expect(unwrap(await client.GET('/health/'))).toEqual({ status: 'ok' })

    server.use(
      http.get(`${API}/health/`, () =>
        HttpResponse.json({ detail: 'Nope.', code: 'not_allowed' }, { status: 403 }),
      ),
    )
    const result = await client.GET('/health/')
    expect(() => unwrap(result)).toThrow(
      expect.objectContaining({ status: 403, code: 'not_allowed', message: 'Nope.' }),
    )
  })

  it('exposes the first message of each invalid field', () => {
    const error = new ApiError(400, {
      detail: 'Invalid input.',
      code: 'invalid',
      errors: { pseudo: ['This pseudo is already taken.'], email: ['Bad.', 'Worse.'] },
    })
    expect(error.fieldErrors).toEqual({ pseudo: 'This pseudo is already taken.', email: 'Bad.' })
    expect(new ApiError(500, undefined).fieldErrors).toEqual({})
  })

  it('keeps a readable message when the error body is not JSON', () => {
    const error = new ApiError(502, undefined)
    expect(error.message).toBe('HTTP 502')
    expect(error.code).toBeNull()
  })
})
