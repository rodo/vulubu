import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../auth/session'
import type { Entry } from '../entries/types'
import i18n from '../i18n'
import { makeEntry, makeWork } from '../test/fixtures'
import { fakeJwt } from '../test/jwt'
import { renderApp } from '../test/render'
import { API, server } from '../test/server'

/** Issue #146 on a fake server: my account, its kinds of works and my entries. */
function serve(workTypes: string[] | null, entries: Entry[] = []) {
  const state = { workTypes, patches: [] as unknown[] }
  const me = () => ({
    email: 'ana@example.org',
    email_verified: true,
    pseudo: 'ana',
    bio: '',
    avatar_url: null,
    default_visibility: 'private',
    language: 'en',
    work_types: state.workTypes,
    date_joined: '2026-03-01T10:00:00Z',
    is_staff: false,
    has_password: true,
  })
  server.use(
    http.post(`${API}/auth/token/refresh/`, () =>
      HttpResponse.json({ access: fakeJwt(900), refresh: 'r2' }),
    ),
    http.get(`${API}/entries/`, ({ request }) =>
      HttpResponse.json({
        results: new URL(request.url).searchParams.has('since') ? [] : entries,
        cursor: 'T1',
        next: null,
      }),
    ),
    http.get(`${API}/me/`, () => HttpResponse.json(me())),
    http.patch(`${API}/me/`, async ({ request }) => {
      const patch = (await request.json()) as { work_types?: string[] }
      state.patches.push(patch)
      if (patch.work_types) state.workTypes = patch.work_types
      return HttpResponse.json(me())
    }),
    http.get(`${API}/users/:pseudo/`, () =>
      HttpResponse.json({
        pseudo: 'ana',
        bio: '',
        avatar_url: null,
        is_following: false,
        date_joined: '2026-03-01T10:00:00Z',
        is_me: true,
        followers_count: 0,
        following_count: 0,
        entry_counts: { book: 0, film: 0, series: 0, video: 0 },
        is_blocked: false,
        friends_count: 0,
        is_friend: false,
        friend_request: 'none',
      }),
    ),
  )
  return state
}

const dune = makeEntry({}, makeWork({ title: 'Dune', type: 'book' }))
const alien = makeEntry({ work_type: 'film' }, makeWork({ title: 'Alien', type: 'film' }))

async function answer(user: ReturnType<typeof userEvent.setup>, question: RegExp, yes: boolean) {
  expect(await screen.findByRole('heading', { name: question })).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: yes ? 'Yes' : 'No' }))
}

describe('Kinds of works of my vulubu (issue #146)', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  it('asks in a carousel until I choose, with a broccoli in the middle', async () => {
    const state = serve(null, [dune, alien])
    const user = userEvent.setup()
    renderApp('/')

    await answer(user, /books/, true)
    await answer(user, /films/, false)
    // The broccoli changes nothing, but answers back.
    await answer(user, /broccoli/, true)
    expect(await screen.findByRole('heading', { name: /Excellent taste/ })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    await answer(user, /series/, true)
    await answer(user, /videos/, false)

    // Shows are not in this app: they stay enabled.
    await waitFor(() => expect(state.workTypes).toEqual(['book', 'series', 'show']))
    expect(await screen.findAllByText('Dune')).not.toHaveLength(0)
    expect(screen.queryAllByText('Alien')).toHaveLength(0)
  })

  it('starts again when every kind is refused, and Skip keeps them all', async () => {
    const state = serve(null)
    const user = userEvent.setup()
    renderApp('/')

    await answer(user, /books/, false)
    await answer(user, /films/, false)
    await answer(user, /broccoli/, false)
    await user.click(await screen.findByRole('button', { name: 'Continue' }))
    await answer(user, /series/, false)
    await answer(user, /videos/, false)
    expect(await screen.findByRole('alert')).toHaveTextContent('Keep at least one kind of work')
    expect(screen.getByRole('heading', { name: /books/ })).toBeInTheDocument()
    expect(state.patches).toEqual([])

    await user.click(screen.getByRole('button', { name: 'Skip' }))
    await waitFor(() =>
      expect(state.workTypes).toEqual(['book', 'film', 'series', 'video', 'show']),
    )
  })

  it('shows only my kinds of works in my entries and on the add page', async () => {
    serve(['book', 'show'], [dune, alien])
    const user = userEvent.setup()
    renderApp('/')

    expect(await screen.findAllByText('Dune')).not.toHaveLength(0)
    expect(screen.queryAllByText('Alien')).toHaveLength(0)
    // A single kind of work: nothing to choose.
    expect(screen.queryByRole('group', { name: 'Type' })).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: /books/ })).not.toBeInTheDocument()

    await user.click(screen.getByRole('link', { name: 'Add' }))
    const types = await screen.findByRole('group', { name: 'Type of work' })
    expect(
      within(types)
        .getAllByRole('button')
        .map((b) => b.textContent),
    ).toEqual(['Book'])
  })

  it('changes my kinds of works from my profile, keeping the last one and the shows', async () => {
    const state = serve(['book', 'film'])
    const user = userEvent.setup()
    renderApp('/profile')

    const settings = await screen.findByRole('group', { name: 'Kinds of works' })
    await user.click(within(settings).getByRole('switch', { name: 'Films' }))
    await waitFor(() => expect(state.workTypes).toEqual(['book']))
    // Never none: the last one stays on.
    expect(await within(settings).findByRole('switch', { name: 'Books' })).toBeDisabled()

    await user.click(within(settings).getByRole('switch', { name: 'Videos' }))
    await waitFor(() => expect(state.workTypes).toEqual(['book', 'video']))
  })

  it('shows my choice as it is when I chose only shows on Android', async () => {
    const state = serve(['show'])
    const user = userEvent.setup()
    renderApp('/profile')

    const settings = await screen.findByRole('group', { name: 'Kinds of works' })
    for (const name of ['Books', 'Films', 'Series', 'Videos']) {
      expect(within(settings).getByRole('switch', { name })).not.toBeChecked()
    }
    await user.click(within(settings).getByRole('switch', { name: 'Films' }))
    await waitFor(() => expect(state.workTypes).toEqual(['film', 'show']))
  })
})
