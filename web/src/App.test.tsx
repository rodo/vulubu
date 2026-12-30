import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY, type AuthSession } from './auth/session'
import i18n from './i18n'
import { fakeJwt } from './test/jwt'
import { renderApp } from './test/render'
import { API, server } from './test/server'

const me = {
  email: 'ana@example.org',
  email_verified: true,
  pseudo: 'ana',
  bio: '',
  avatar_url: null,
  default_visibility: 'private',
  language: 'en',
  date_joined: '2026-12-01T10:00:00Z',
  is_staff: false,
  has_password: true,
}

let session: AuthSession

function renderAt(path: string) {
  const app = renderApp(path)
  session = app.session
  return app.router
}

function serveTokensAndMe() {
  server.use(
    http.post(`${API}/auth/token/`, () =>
      HttpResponse.json({ access: fakeJwt(900), refresh: 'r1' }),
    ),
    http.post(`${API}/auth/token/refresh/`, () =>
      HttpResponse.json({ access: fakeJwt(900), refresh: 'r2' }),
    ),
    http.get(`${API}/entries/`, ({ request }) =>
      request.headers.get('Authorization')
        ? HttpResponse.json({ results: [], cursor: null, next: null })
        : HttpResponse.json({ detail: 'no', code: 'not_authenticated' }, { status: 401 }),
    ),
    http.get(`${API}/me/`, ({ request }) =>
      request.headers.get('Authorization')
        ? HttpResponse.json(me)
        : HttpResponse.json({ detail: 'no', code: 'not_authenticated' }, { status: 401 }),
    ),
  )
}

async function logIn(user: ReturnType<typeof userEvent.setup>, password = 'secret') {
  await user.type(screen.getByLabelText('E-mail address'), 'ana@example.org')
  await user.type(screen.getByLabelText('Password'), password)
  await user.click(screen.getByRole('button', { name: 'Log in' }))
}

describe('authentication screens', () => {
  beforeEach(async () => {
    localStorage.clear()
    delete window.google
    await i18n.changeLanguage('en')
  })
  afterEach(() => session.dispose())

  it('sends an anonymous visitor to the login page, then home after logging in', async () => {
    serveTokensAndMe()
    const user = userEvent.setup()
    const router = renderAt('/')
    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')
    await logIn(user)
    expect(await screen.findByRole('heading', { name: 'My entries' })).toBeInTheDocument()
    expect(localStorage.getItem(REFRESH_KEY)).toBe('r1')
  })

  it('goes back to the page asked for before logging in', async () => {
    serveTokensAndMe()
    const user = userEvent.setup()
    const router = renderAt('/login?next=%2Fabout')
    await logIn(user)
    await waitFor(() => expect(router.state.location.pathname).toBe('/about'))
  })

  it('never redirects outside the web app after logging in', async () => {
    serveTokensAndMe()
    const user = userEvent.setup()
    const router = renderAt('/login?next=%2F%2Fevil.example')
    await logIn(user)
    await waitFor(() => expect(router.state.location.pathname).toBe('/'))
  })

  it('opens home directly when a session is stored', async () => {
    serveTokensAndMe()
    localStorage.setItem(REFRESH_KEY, 'r1')
    renderAt('/')
    expect(await screen.findByRole('heading', { name: 'My entries' })).toBeInTheDocument()
  })

  it('says when the e-mail or password is wrong', async () => {
    server.use(
      http.post(`${API}/auth/token/`, () =>
        HttpResponse.json(
          { detail: 'No active account found', code: 'no_active_account' },
          { status: 401 },
        ),
      ),
    )
    const user = userEvent.setup()
    renderAt('/login')
    await logIn(user, 'wrong')
    expect(await screen.findByRole('alert')).toHaveTextContent('Wrong e-mail address or password.')
  })

  it('offers to send the verification e-mail again', async () => {
    let resentTo: string | null = null
    server.use(
      http.post(`${API}/auth/token/`, () =>
        HttpResponse.json({ detail: 'Confirm', code: 'email_not_verified' }, { status: 403 }),
      ),
      http.post(`${API}/auth/verify-email/resend/`, async ({ request }) => {
        resentTo = ((await request.json()) as { email: string }).email
        return new HttpResponse(null, { status: 204 })
      }),
    )
    const user = userEvent.setup()
    renderAt('/login')
    await logIn(user)
    expect(await screen.findByRole('alert')).toHaveTextContent('Confirm your e-mail address first')
    await user.click(screen.getByRole('button', { name: 'Send the verification e-mail again' }))
    expect(await screen.findByText('Sent: check your inbox.')).toBeInTheDocument()
    expect(resentTo).toBe('ana@example.org')
  })

  it('says when the server cannot be reached', async () => {
    server.use(http.post(`${API}/auth/token/`, () => HttpResponse.error()))
    const user = userEvent.setup()
    renderAt('/login')
    await logIn(user)
    expect(await screen.findByRole('alert')).toHaveTextContent('No connection to the server')
  })

  it('logs out from the bottom of the profile: back to the login page, session and artwork forgotten', async () => {
    const deleteCache = vi.fn(() => Promise.resolve(true))
    vi.stubGlobal('caches', { delete: deleteCache })
    serveTokensAndMe()
    server.use(
      http.post(`${API}/auth/logout/`, () => new HttpResponse(null, { status: 204 })),
      http.get(`${API}/users/ana/`, () =>
        HttpResponse.json({ detail: 'Not found.', code: 'not_found' }, { status: 404 }),
      ),
    )
    localStorage.setItem(REFRESH_KEY, 'r1')
    const user = userEvent.setup()
    renderAt('/')
    await screen.findByRole('heading', { name: 'My entries' })
    expect(screen.queryByRole('button', { name: 'Log out' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('link', { name: 'Profile' }))
    await user.click(await screen.findByRole('button', { name: 'Log out' }))
    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeInTheDocument()
    expect(localStorage.getItem(REFRESH_KEY)).toBeNull()
    expect(deleteCache).toHaveBeenCalledWith('vulubu-artwork')
    vi.unstubAllGlobals()
  })

  it('signs up, shows the errors of each field, then asks to check the inbox', async () => {
    let body: Record<string, string> = {}
    let attempt = 0
    server.use(
      http.post(`${API}/auth/register/`, async ({ request }) => {
        body = (await request.json()) as Record<string, string>
        attempt++
        return attempt === 1
          ? HttpResponse.json(
              {
                detail: 'Invalid input.',
                code: 'invalid',
                errors: { pseudo: ['This pseudo is already taken.'] },
              },
              { status: 400 },
            )
          : HttpResponse.json(me, { status: 201 })
      }),
    )
    const user = userEvent.setup()
    renderAt('/signup')
    await user.type(screen.getByLabelText('E-mail address'), 'ana@example.org')
    await user.type(screen.getByLabelText('Pseudo'), 'ana')
    await user.type(screen.getByLabelText('Password'), 'a long passphrase')
    await user.selectOptions(screen.getByLabelText('Language of the e-mails'), 'fr')
    await user.click(screen.getByRole('button', { name: 'Create my account' }))
    expect(await screen.findByText('This pseudo is already taken.')).toBeInTheDocument()
    expect(screen.getByLabelText('Pseudo')).toHaveAttribute('aria-invalid', 'true')

    await user.clear(screen.getByLabelText('Pseudo'))
    await user.type(screen.getByLabelText('Pseudo'), 'ana2')
    await user.click(screen.getByRole('button', { name: 'Create my account' }))
    expect(await screen.findByRole('heading', { name: 'Check your inbox' })).toBeInTheDocument()
    expect(body).toEqual({
      email: 'ana@example.org',
      pseudo: 'ana2',
      password: 'a long passphrase',
      language: 'fr',
    })
  })

  it('sends a password reset link', async () => {
    server.use(
      http.post(`${API}/auth/password/reset/`, () => new HttpResponse(null, { status: 204 })),
    )
    const user = userEvent.setup()
    renderAt('/password-reset')
    await user.type(screen.getByLabelText('E-mail address'), 'ana@example.org')
    await user.click(screen.getByRole('button', { name: 'Send the link' }))
    expect(await screen.findByRole('status')).toHaveTextContent(
      'If an account uses ana@example.org',
    )
  })

  it('creates an account with Google after choosing a pseudo', async () => {
    const bodies: Record<string, string>[] = []
    server.use(
      http.post(`${API}/auth/google/`, async ({ request }) => {
        const body = (await request.json()) as Record<string, string>
        bodies.push(body)
        return body.pseudo
          ? HttpResponse.json(
              { access: fakeJwt(900), refresh: 'g1', created: true },
              { status: 201 },
            )
          : HttpResponse.json(
              { detail: 'Choose a pseudo.', code: 'pseudo_required', errors: {} },
              { status: 400 },
            )
      }),
      http.get(`${API}/entries/`, () =>
        HttpResponse.json({ results: [], cursor: null, next: null }),
      ),
    )
    let giveCredential: (token: string) => void = () => {}
    window.google = {
      accounts: {
        id: {
          initialize: (config) => {
            giveCredential = (token) => config.callback({ credential: token })
          },
          renderButton: (parent) => {
            parent.textContent = 'Continue with Google'
          },
          disableAutoSelect: () => {},
        },
      },
    }
    const user = userEvent.setup()
    renderAt('/login')
    await screen.findByText('Continue with Google')
    giveCredential('google-id-token')
    expect(await screen.findByRole('heading', { name: 'Choose your pseudo' })).toBeInTheDocument()
    await user.type(screen.getByLabelText('Pseudo'), 'ana')
    await user.click(screen.getByRole('button', { name: 'Create my account' }))
    expect(await screen.findByRole('heading', { name: 'My entries' })).toBeInTheDocument()
    expect(bodies).toEqual([
      { id_token: 'google-id-token', language: 'en' },
      { id_token: 'google-id-token', language: 'en', pseudo: 'ana' },
    ])
  })

  it('is translated into French, and the About page is public', async () => {
    await i18n.changeLanguage('fr')
    renderAt('/about')
    expect(screen.getByRole('heading', { name: 'À propos' })).toBeInTheDocument()
  })

  it('has a not found page', () => {
    renderAt('/nowhere')
    expect(screen.getByRole('heading', { name: 'Page not found' })).toBeInTheDocument()
  })
})
