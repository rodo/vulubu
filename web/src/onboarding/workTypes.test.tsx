import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../auth/session'
import { moved, orderedTypes, orderToSave } from '../entries/myTypes'
import type { Entry } from '../entries/types'
import i18n from '../i18n'
import { makeEntry, makeWork } from '../test/fixtures'
import { fakeJwt } from '../test/jwt'
import { renderApp } from '../test/render'
import { API, server } from '../test/server'

/** Issue #146 on a fake server: my account, its kinds of works and my entries. */
function serve(workTypes: string[] | null, entries: Entry[] = [], order: string[] | null = null) {
  const state = { workTypes, order, patches: [] as unknown[] }
  const me = () => ({
    email: 'ana@example.org',
    email_verified: true,
    pseudo: 'ana',
    bio: '',
    avatar_url: null,
    default_visibility: 'private',
    language: 'en',
    work_types: state.workTypes,
    work_types_order: state.order,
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
      const patch = (await request.json()) as {
        work_types?: string[]
        work_types_order?: string[]
      }
      state.patches.push(patch)
      if (patch.work_types) state.workTypes = patch.work_types
      if (patch.work_types_order) state.order = patch.work_types_order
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
        entry_counts: { book: 0, film: 0, series: 0, video: 0, show: 0 },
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
    await answer(user, /series/, true)
    // The broccoli changes nothing, but answers back.
    await answer(user, /broccoli/, true)
    expect(await screen.findByRole('heading', { name: /Excellent taste/ })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Continue' }))
    await answer(user, /videos/, false)
    await answer(user, /shows/, true)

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
    await answer(user, /series/, false)
    await answer(user, /broccoli/, false)
    await user.click(await screen.findByRole('button', { name: 'Continue' }))
    await answer(user, /videos/, false)
    await answer(user, /shows/, false)
    expect(await screen.findByRole('alert')).toHaveTextContent('Keep at least one kind of work')
    expect(screen.getByRole('heading', { name: /books/ })).toBeInTheDocument()
    expect(state.patches).toEqual([])

    await user.click(screen.getByRole('button', { name: 'Skip' }))
    await waitFor(() =>
      expect(state.workTypes).toEqual(['book', 'film', 'series', 'video', 'show']),
    )
  })

  it('shows only my kinds of works in my entries and on the add page', async () => {
    serve(['book'], [dune, alien])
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

  it('changes my kinds of works from my profile, keeping the last one', async () => {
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

  it('shows the shows like the other kinds (issue #107)', async () => {
    const state = serve(['show'])
    const user = userEvent.setup()
    renderApp('/profile')

    const settings = await screen.findByRole('group', { name: 'Kinds of works' })
    for (const name of ['Books', 'Films', 'Series', 'Videos']) {
      expect(within(settings).getByRole('switch', { name })).not.toBeChecked()
    }
    // The last one on stays on.
    expect(within(settings).getByRole('switch', { name: 'Shows' })).toBeDisabled()
    await user.click(within(settings).getByRole('switch', { name: 'Films' }))
    await waitFor(() => expect(state.workTypes).toEqual(['film', 'show']))
  })
})

describe('Order of the kinds of works (issue #166)', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  it('moves a kind up and down from my profile', async () => {
    const state = serve(['book', 'film', 'series'], [], ['book', 'show', 'film', 'series', 'video'])
    const user = userEvent.setup()
    renderApp('/profile')

    const order = await screen.findByRole('list', { name: 'Order of the kinds of works' })
    const names = () =>
      within(order)
        .getAllByRole('switch')
        .map((item) => item.closest('label')?.textContent)
    expect(names()).toEqual(['Books', 'Shows', 'Films', 'Series', 'Videos'])
    await user.click(within(order).getByRole('button', { name: 'Move Series up' }))
    await waitFor(() => expect(state.order).toEqual(['book', 'show', 'series', 'film', 'video']))
    await waitFor(() => expect(names()).toEqual(['Books', 'Shows', 'Series', 'Films', 'Videos']))
    // A kind turned off keeps its place and moves like the others.
    await user.click(within(order).getByRole('button', { name: 'Move Videos up' }))
    await waitFor(() => expect(state.order).toEqual(['book', 'show', 'series', 'video', 'film']))
    expect(within(order).getByRole('button', { name: 'Move Books up' })).toBeDisabled()
  })

  it('lists my kinds in my order, the first one chosen by default on the add page', async () => {
    serve(['book', 'film', 'series'], [dune, alien], ['series', 'film', 'book'])
    const user = userEvent.setup()
    renderApp('/')

    // My account loaded: my kinds, in my order.
    await waitFor(() =>
      expect(
        within(screen.getByRole('group', { name: 'Type' }))
          .getAllByRole('button')
          .map((b) => b.textContent),
      ).toEqual(['📺 Series', '🎬 Films', '📚 Books']),
    )

    await user.click(screen.getByRole('link', { name: 'Add' }))
    const types = await screen.findByRole('group', { name: 'Type of work' })
    const buttons = within(types).getAllByRole('button')
    expect(buttons.map((b) => b.textContent)).toEqual(['Series', 'Film', 'Book'])
    expect(buttons[0]).toHaveAttribute('aria-pressed', 'true')
  })
})

describe('Order helpers', () => {
  it('ignores unknown kinds, adds missing ones at the end and keeps the others in place', () => {
    expect(orderedTypes(['series', 'show', 'comic', 'series'])).toEqual([
      'series',
      'show',
      'book',
      'film',
      'video',
    ])
    expect(orderedTypes(null)).toEqual(['book', 'film', 'series', 'video', 'show'])
    // A kind this app does not know (a newer app's) keeps its place.
    expect(
      orderToSave(
        ['film', 'book', 'series', 'video', 'show'],
        ['comic', 'book', 'film', 'series', 'video', 'show'],
      ),
    ).toEqual(['comic', 'film', 'book', 'series', 'video', 'show'])
    expect(orderToSave(['video', 'book', 'film', 'series', 'show'], null)).toEqual([
      'video',
      'book',
      'film',
      'series',
      'show',
    ])
    expect(moved(['a', 'b', 'c'], 2, 0)).toEqual(['c', 'a', 'b'])
  })
})
