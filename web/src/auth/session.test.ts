import { http, HttpResponse } from 'msw'
import { createApiClient, setAuthHooks } from '../api/client'
import { fakeJwt } from '../test/jwt'
import { API, server } from '../test/server'
import { AuthSession, REFRESH_KEY, tokenExpiry } from './session'

const client = createApiClient(API)

function newSession(): AuthSession {
  const session = new AuthSession(client, localStorage)
  setAuthHooks(session)
  return session
}

function refreshHandler(answer: () => Response) {
  const calls: string[] = []
  server.use(
    http.post(`${API}/auth/token/refresh/`, async ({ request }) => {
      calls.push(((await request.json()) as { refresh: string }).refresh)
      return answer()
    }),
  )
  return calls
}

describe('AuthSession', () => {
  let session: AuthSession | null = null

  beforeEach(() => localStorage.clear())
  afterEach(() => {
    session?.dispose()
    session = null
    setAuthHooks(null)
  })

  it('starts logged in when a refresh token is stored', () => {
    localStorage.setItem(REFRESH_KEY, 'r1')
    session = newSession()
    expect(session.getStatus()).toBe('authenticated')
    localStorage.clear()
    expect(newSession().getStatus()).toBe('anonymous')
  })

  it('logs in with e-mail and password and keeps the refresh token', async () => {
    const access = fakeJwt(900)
    server.use(http.post(`${API}/auth/token/`, () => HttpResponse.json({ access, refresh: 'r1' })))
    session = newSession()
    const changes: string[] = []
    session.subscribe(() => changes.push(session!.getStatus()))
    await session.signIn('ana@example.org', 'secret')
    expect(session.getStatus()).toBe('authenticated')
    expect(changes).toEqual(['authenticated'])
    expect(localStorage.getItem(REFRESH_KEY)).toBe('r1')
    expect(await session.accessToken()).toBe(access)
  })

  it('refreshes only once for concurrent requests, and keeps the rotated token', async () => {
    localStorage.setItem(REFRESH_KEY, 'r1')
    const access = fakeJwt(900)
    const calls = refreshHandler(() => HttpResponse.json({ access, refresh: 'r2' }))
    session = newSession()
    const tokens = await Promise.all([
      session.accessToken(),
      session.accessToken(),
      session.accessToken(),
    ])
    expect(tokens).toEqual([access, access, access])
    expect(calls).toEqual(['r1'])
    expect(localStorage.getItem(REFRESH_KEY)).toBe('r2')
  })

  it('refreshes an access token about to expire', async () => {
    const soon = fakeJwt(10)
    const fresh = fakeJwt(900, 'fresh')
    server.use(
      http.post(`${API}/auth/token/`, () => HttpResponse.json({ access: soon, refresh: 'r1' })),
    )
    const calls = refreshHandler(() => HttpResponse.json({ access: fresh, refresh: 'r2' }))
    session = newSession()
    await session.signIn('ana@example.org', 'secret')
    expect(await session.accessToken()).toBe(fresh)
    expect(calls).toEqual(['r1'])
  })

  it('logs out when the server refuses the refresh token', async () => {
    localStorage.setItem(REFRESH_KEY, 'r1')
    refreshHandler(() =>
      HttpResponse.json(
        { detail: 'Token is blacklisted', code: 'token_not_valid' },
        { status: 401 },
      ),
    )
    session = newSession()
    expect(await session.accessToken()).toBeNull()
    expect(session.getStatus()).toBe('anonymous')
    expect(localStorage.getItem(REFRESH_KEY)).toBeNull()
  })

  it('stays logged in when the network is down', async () => {
    localStorage.setItem(REFRESH_KEY, 'r1')
    refreshHandler(() => HttpResponse.error())
    session = newSession()
    expect(await session.refresh()).toBe(false)
    expect(session.getStatus()).toBe('authenticated')
    expect(localStorage.getItem(REFRESH_KEY)).toBe('r1')
  })

  it('stays logged in on a server error or a throttled refresh', async () => {
    localStorage.setItem(REFRESH_KEY, 'r1')
    refreshHandler(() =>
      HttpResponse.json({ detail: 'slow down', code: 'throttled' }, { status: 429 }),
    )
    session = newSession()
    expect(await session.refresh()).toBe(false)
    expect(session.getStatus()).toBe('authenticated')
  })

  it('follows a logout or a login in another tab', () => {
    localStorage.setItem(REFRESH_KEY, 'r1')
    session = newSession()
    localStorage.removeItem(REFRESH_KEY)
    window.dispatchEvent(new StorageEvent('storage', { key: REFRESH_KEY, newValue: null }))
    expect(session.getStatus()).toBe('anonymous')
    localStorage.setItem(REFRESH_KEY, 'r9')
    window.dispatchEvent(new StorageEvent('storage', { key: REFRESH_KEY, newValue: 'r9' }))
    expect(session.getStatus()).toBe('authenticated')
  })

  it('blacklists the refresh token on logout, and forgets it even offline', async () => {
    const sent: string[] = []
    server.use(
      http.post(`${API}/auth/logout/`, async ({ request }) => {
        sent.push(((await request.json()) as { refresh: string }).refresh)
        return new HttpResponse(null, { status: 204 })
      }),
    )
    localStorage.setItem(REFRESH_KEY, 'r1')
    session = newSession()
    await session.signOut()
    expect(sent).toEqual(['r1'])
    expect(session.getStatus()).toBe('anonymous')

    server.use(http.post(`${API}/auth/logout/`, () => HttpResponse.error()))
    localStorage.setItem(REFRESH_KEY, 'r2')
    const offline = newSession()
    await offline.signOut()
    expect(offline.getStatus()).toBe('anonymous')
    expect(localStorage.getItem(REFRESH_KEY)).toBeNull()
    offline.dispose()
  })

  it('passes the pseudo_required answer of Google on', async () => {
    server.use(
      http.post(`${API}/auth/google/`, () =>
        HttpResponse.json(
          { detail: 'Choose a pseudo.', code: 'pseudo_required', errors: {} },
          { status: 400 },
        ),
      ),
    )
    session = newSession()
    await expect(session.signInWithGoogle('id-token', 'fr')).rejects.toMatchObject({
      code: 'pseudo_required',
    })
    expect(session.getStatus()).toBe('anonymous')
  })

  it('reads the expiry of a JWT', () => {
    const exp = tokenExpiry(fakeJwt(60))
    expect(exp).toBeGreaterThan(Date.now() / 1000)
    expect(tokenExpiry('not-a-jwt')).toBeNull()
  })
})
