import { http, HttpResponse } from 'msw'
import { API, server } from '../test/server'
import { ApiError, createApiClient, setAccessTokenProvider, unwrap } from './client'

describe('API client', () => {
  afterEach(() => setAccessTokenProvider(() => null))

  it('announces the work types it can show', async () => {
    let types: string | null = null
    server.use(
      http.get(`${API}/health/`, ({ request }) => {
        types = request.headers.get('X-Vulubu-Types')
        return HttpResponse.json({ status: 'ok' })
      }),
    )
    await createApiClient(API).GET('/health/')
    expect(types).toBe('book,film,series,video')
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
    setAccessTokenProvider(() => 'abc')
    await client.GET('/health/')
    expect(seen).toEqual([null, 'Bearer abc'])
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
    expect(() => unwrap(result)).toThrow(ApiError)
    expect(() => unwrap(result)).toThrow(
      expect.objectContaining({ status: 403, code: 'not_allowed', message: 'Nope.' }),
    )
  })

  it('keeps a readable message when the error body is not JSON', () => {
    const error = new ApiError(502, undefined)
    expect(error.message).toBe('HTTP 502')
    expect(error.code).toBeNull()
  })
})
