import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../../auth/session'
import i18n from '../../i18n'
import * as profileApi from '../../profile/api'
import type { Me } from '../../profile/api'
import { fakeJwt } from '../../test/jwt'
import { renderApp } from '../../test/render'
import { API, server } from '../../test/server'

function makeMe(patch: Partial<Me> = {}): Me {
  return {
    email: 'ana@example.org',
    email_verified: true,
    pseudo: 'ana',
    bio: '',
    avatar_url: null,
    default_visibility: 'private',
    language: 'en',
    date_joined: '2026-03-01T10:00:00Z',
    is_staff: false,
    has_password: true,
    ...patch,
  }
}

/** The session, my entries, my profile (PATCH applied in memory) and my public counts. */
function serve(initial: Partial<Me> = {}) {
  let me = makeMe(initial)
  const patches: Record<string, unknown>[] = []
  server.use(
    http.post(`${API}/auth/token/refresh/`, () =>
      HttpResponse.json({ access: fakeJwt(900), refresh: 'r2' }),
    ),
    http.post(`${API}/auth/logout/`, () => new HttpResponse(null, { status: 204 })),
    http.get(`${API}/entries/`, () => HttpResponse.json({ results: [], cursor: 'T1', next: null })),
    http.get(`${API}/me/`, () => HttpResponse.json(me)),
    http.patch(`${API}/me/`, async ({ request }) => {
      const patch = (await request.json()) as Record<string, unknown>
      patches.push(patch)
      if (patch.pseudo === 'taken') {
        return HttpResponse.json(
          {
            detail: 'This pseudo is taken.',
            code: 'invalid',
            errors: { pseudo: ['This pseudo is taken.'] },
          },
          { status: 400 },
        )
      }
      me = { ...me, ...patch } as Me
      return HttpResponse.json(me)
    }),
    http.get(`${API}/users/:pseudo/`, () =>
      HttpResponse.json({
        pseudo: me.pseudo,
        bio: me.bio,
        avatar_url: me.avatar_url,
        is_following: false,
        date_joined: me.date_joined,
        is_me: true,
        followers_count: 3,
        following_count: 1,
        entry_counts: { book: 0, film: 0, series: 0, video: 0 },
        is_blocked: false,
      }),
    ),
  )
  return { patches, current: () => me }
}

describe('Profile, settings and About (#105)', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  afterEach(async () => {
    await i18n.changeLanguage('en')
  })

  it('changes the pseudo and the bio; a refused pseudo shows the reason by the field', async () => {
    const { patches } = serve()
    const user = userEvent.setup()
    renderApp('/profile')

    const pseudo = await screen.findByLabelText('Pseudo')
    const save = screen.getByRole('button', { name: 'Save' })
    expect(save).toBeDisabled()
    expect(await screen.findByRole('link', { name: '1 following' })).toHaveAttribute(
      'href',
      '/profile/following',
    )
    expect(screen.getByRole('link', { name: '3 followers' })).toHaveAttribute(
      'href',
      '/profile/followers',
    )

    await user.clear(pseudo)
    await user.type(pseudo, 'taken')
    await user.click(save)
    expect(await screen.findByText('This pseudo is taken.')).toBeInTheDocument()
    expect(pseudo).toHaveAttribute('aria-invalid', 'true')

    await user.clear(pseudo)
    await user.type(pseudo, 'ana.b')
    await user.type(screen.getByLabelText('Bio'), 'Lectrice du soir')
    expect(screen.getByText('484 characters left')).toBeInTheDocument()
    await user.click(save)
    expect(await screen.findByText('Saved.')).toBeInTheDocument()
    expect(patches.at(-1)).toEqual({ pseudo: 'ana.b', bio: 'Lectrice du soir' })
    expect(screen.getByText('ana.b', { selector: '.profile-pseudo' })).toBeInTheDocument()
  })

  it('saves the default visibility as soon as it is chosen', async () => {
    const { patches } = serve()
    const user = userEvent.setup()
    renderApp('/profile')

    const group = await screen.findByRole('group', { name: 'Visibility of new entries' })
    expect(within(group).getByRole('radio', { name: /Private/ })).toBeChecked()
    await user.click(within(group).getByRole('radio', { name: /Public/ }))
    await waitFor(() => expect(patches).toEqual([{ default_visibility: 'public' }]))
    expect(within(group).getByRole('radio', { name: /Public/ })).toBeChecked()
  })

  it('switches the language of the account, and the web app with it', async () => {
    const { patches } = serve()
    const user = userEvent.setup()
    renderApp('/profile')

    await user.selectOptions(await screen.findByLabelText('Language'), 'fr')
    expect(await screen.findByRole('heading', { name: 'Mon profil' })).toBeInTheDocument()
    expect(patches).toEqual([{ language: 'fr' }])
    expect(document.documentElement.lang).toBe('fr')
  })

  it('speaks the language of the account once logged in', async () => {
    serve({ language: 'fr' })
    renderApp('/profile')
    expect(await screen.findByRole('heading', { name: 'Mon profil' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Profil' })).toBeInTheDocument()
  })

  it('uploads a photo as the avatar, then removes it', async () => {
    const state = serve()
    // jsdom's FormData cannot go through Node's fetch: the request itself is checked in
    // api.test.ts, here the page around it.
    const upload = vi.spyOn(profileApi, 'uploadAvatar').mockImplementation(async () => ({
      ...state.current(),
      avatar_url: 'http://localhost/media/a.webp',
    }))
    server.use(
      http.delete(`${API}/me/avatar/`, () =>
        HttpResponse.json({ ...state.current(), avatar_url: null }),
      ),
    )
    const user = userEvent.setup()
    try {
      renderApp('/profile')
      await screen.findByRole('button', { name: 'Add a photo' })
      const input = document.querySelector<HTMLInputElement>('input[type="file"]')!
      expect(input).toHaveAttribute('accept', 'image/*')
      const file = new File(['png'], 'me.png', { type: 'image/png' })
      await user.upload(input, file)
      expect(await screen.findByRole('button', { name: 'Remove the photo' })).toBeInTheDocument()
      expect(upload).toHaveBeenCalledWith(expect.anything(), file)

      await user.click(screen.getByRole('button', { name: 'Remove the photo' }))
      expect(await screen.findByRole('button', { name: 'Add a photo' })).toBeInTheDocument()
    } finally {
      upload.mockRestore()
    }
  })

  it('downloads the export as a JSON file', async () => {
    serve()
    server.use(
      http.get(`${API}/me/export/`, () =>
        HttpResponse.json({ profile: { pseudo: 'ana' }, entries: [] }),
      ),
    )
    const created: Blob[] = []
    const clicks: string[] = []
    URL.createObjectURL = vi.fn((blob: Blob) => {
      created.push(blob)
      return 'blob:export'
    })
    URL.revokeObjectURL = vi.fn()
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
      this: HTMLAnchorElement,
    ) {
      clicks.push(this.download)
    })
    const user = userEvent.setup()
    try {
      renderApp('/profile')
      await user.click(await screen.findByRole('button', { name: 'Export my data (JSON)' }))
      expect(await screen.findByText('Export downloaded.')).toBeInTheDocument()
      expect(clicks).toEqual(['vulubu-export.json'])
      expect(JSON.parse(await created[0]!.text())).toEqual({
        profile: { pseudo: 'ana' },
        entries: [],
      })
    } finally {
      click.mockRestore()
    }
  })

  it('deletes the account after the password, then shows the login page', async () => {
    serve()
    const bodies: Record<string, unknown>[] = []
    server.use(
      http.delete(`${API}/me/`, async ({ request }) => {
        const body = (await request.json()) as Record<string, unknown>
        bodies.push(body)
        return body.password === 'secret'
          ? new HttpResponse(null, { status: 204 })
          : HttpResponse.json(
              {
                detail: 'Wrong password.',
                code: 'wrong_password',
                errors: { password: ['Wrong password.'] },
              },
              { status: 400 },
            )
      }),
    )
    const user = userEvent.setup()
    renderApp('/profile')

    await user.click(await screen.findByRole('button', { name: 'Delete my account' }))
    const form = screen.getByRole('form', { name: 'Delete my account' })
    expect(form).toHaveTextContent('deleted for good')
    const confirm = within(form).getByRole('button', { name: 'Delete my account for good' })
    expect(confirm).toBeDisabled()
    await user.type(within(form).getByLabelText('Password'), 'oops')
    await user.click(confirm)
    expect(await within(form).findByText('Wrong password.')).toBeInTheDocument()

    await user.clear(within(form).getByLabelText('Password'))
    await user.type(within(form).getByLabelText('Password'), 'secret')
    await user.click(confirm)
    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeInTheDocument()
    expect(bodies.at(-1)).toEqual({ password: 'secret' })
    expect(localStorage.getItem(REFRESH_KEY)).toBeNull()
  })

  it('asks the pseudo instead of a password for an account created with Google', async () => {
    serve({ has_password: false })
    let body: unknown = null
    server.use(
      http.delete(`${API}/me/`, async ({ request }) => {
        body = await request.json()
        return new HttpResponse(null, { status: 204 })
      }),
    )
    const user = userEvent.setup()
    renderApp('/profile')

    await user.click(await screen.findByRole('button', { name: 'Delete my account' }))
    expect(screen.queryByLabelText('Password')).not.toBeInTheDocument()
    await user.type(screen.getByLabelText('Type your pseudo (ana) to confirm'), 'ana')
    await user.click(screen.getByRole('button', { name: 'Delete my account for good' }))
    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeInTheDocument()
    expect(body).toEqual({ pseudo: 'ana' })
  })

  it('lists my following, with Follow', async () => {
    serve()
    server.use(
      http.get(`${API}/me/following/`, () =>
        HttpResponse.json([{ pseudo: 'marie', bio: '', avatar_url: null, is_following: true }]),
      ),
    )
    renderApp('/profile/following')
    const list = await screen.findByRole('list', { name: 'Following' })
    expect(within(list).getByRole('link', { name: /marie/ })).toHaveAttribute(
      'href',
      '/users/marie',
    )
    expect(within(list).getByRole('button', { name: 'Following' })).toBeInTheDocument()
  })

  it('lists the accounts I blocked, and unblocks one', async () => {
    serve()
    let blocked = true
    server.use(
      http.get(`${API}/me/blocked/`, () =>
        HttpResponse.json(
          blocked ? [{ pseudo: 'troll', bio: '', avatar_url: null, is_following: false }] : [],
        ),
      ),
      http.delete(`${API}/users/troll/block/`, () => {
        blocked = false
        return new HttpResponse(null, { status: 204 })
      }),
    )
    const user = userEvent.setup()
    renderApp('/profile/blocked')

    await user.click(await screen.findByRole('button', { name: 'Unblock' }))
    expect(await screen.findByText('You blocked nobody.')).toBeInTheDocument()
  })

  it('logs out from the bottom of the profile, with About and the version', async () => {
    serve()
    const user = userEvent.setup()
    renderApp('/profile')

    expect(await screen.findByRole('link', { name: 'About' })).toHaveAttribute('href', '/about')
    expect(screen.getByText(/^Version /)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Log out' }))
    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeInTheDocument()
  })

  it('shows the About page with the TMDB logo, the sources and the links', async () => {
    localStorage.clear()
    await i18n.changeLanguage('fr')
    renderApp('/about')

    expect(await screen.findByRole('heading', { name: 'À propos' })).toBeInTheDocument()
    expect(screen.getByRole('img', { name: 'TMDB' })).toBeInTheDocument()
    expect(
      screen.getByText('This product uses the TMDB API but is not endorsed or certified by TMDB.'),
    ).toBeInTheDocument()
    expect(screen.getByText(/TVmaze, sous licence CC BY-SA/)).toBeInTheDocument()
    expect(screen.getByText(/YouTube, Vimeo et Dailymotion/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Politique de confidentialité' })).toHaveAttribute(
      'href',
      '/accounts/privacy/?lang=fr',
    )
    expect(screen.getByRole('link', { name: "L'app Android sur Google Play" })).toHaveAttribute(
      'href',
      'https://play.google.com/store/apps/details?id=org.quiedeville.vulubu',
    )
  })
})
