import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../../auth/session'
import type { Entry, Work } from '../../entries/types'
import i18n from '../../i18n'
import type { PublicProfile, SharedEntry, WorkDetail } from '../../social/api'
import { makeEntry, makeWork } from '../../test/fixtures'
import { fakeJwt } from '../../test/jwt'
import { renderApp } from '../../test/render'
import { API, server } from '../../test/server'

function shared(patch: Partial<SharedEntry> = {}, work: Work = makeWork()): SharedEntry {
  return {
    id: crypto.randomUUID(),
    author: { pseudo: 'marie', avatar_url: null },
    work,
    work_type: work.type,
    finished_on: '2026-12-20',
    status: 'finished',
    rating_objective: 4,
    rating_personal: 5,
    shared_note: '',
    quote: '',
    visibility: 'public',
    book_format: null,
    medium: null,
    language_version: null,
    seasons_watched: null,
    performance_id: null,
    latest_viewing: null,
    created_at: '2026-12-20T10:00:00Z',
    ...patch,
  }
}

function profile(patch: Partial<PublicProfile> = {}): PublicProfile {
  return {
    pseudo: 'marie',
    bio: 'Lectrice',
    avatar_url: null,
    is_following: false,
    date_joined: '2026-03-01T10:00:00Z',
    is_me: false,
    followers_count: 1,
    following_count: 2,
    entry_counts: { book: 3, film: 1, series: 0, video: 0 },
    is_blocked: false,
    friends_count: 0,
    is_friend: false,
    friend_request: 'none',
    ...patch,
  }
}

/** The session, my entries and my profile; each test adds its own routes. */
function serve(entries: Entry[] = []) {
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
    http.get(`${API}/me/`, () =>
      HttpResponse.json({ pseudo: 'moi', default_visibility: 'friends' }),
    ),
  )
}

/** Records the query of each feed call; `pages` maps a cursor ('' for the first) to a page. */
function serveFeed(pages: Record<string, { results: SharedEntry[]; next: string | null }>) {
  const queries: URLSearchParams[] = []
  server.use(
    http.get(`${API}/feed/`, ({ request }) => {
      const query = new URL(request.url).searchParams
      queries.push(query)
      return HttpResponse.json(pages[query.get('cursor') ?? ''] ?? { results: [], next: null })
    }),
  )
  return queries
}

describe('Social pages', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  describe('Feed', () => {
    it('lists the entries of followed accounts, shared texts as plain text, page by page', async () => {
      serve()
      const queries = serveFeed({
        '': {
          results: [
            shared({
              shared_note: '<b>Superbe</b> <img src=x onerror=alert(1)>',
              quote: 'Ceci tuera cela.',
            }),
          ],
          next: 'C2',
        },
        C2: {
          results: [
            shared(
              { author: { pseudo: 'paul', avatar_url: null } },
              makeWork({ title: 'Ruy Blas' }),
            ),
          ],
          next: null,
        },
      })
      const user = userEvent.setup()
      renderApp('/feed')

      const list = await screen.findByRole('list', { name: 'Feed' })
      expect(within(list).getByRole('link', { name: 'Les Misérables' })).toBeInTheDocument()
      expect(within(list).getByRole('link', { name: 'marie' })).toHaveAttribute(
        'href',
        '/users/marie',
      )
      // Never HTML: the markup is shown as typed.
      expect(
        within(list).getByText('<b>Superbe</b> <img src=x onerror=alert(1)>'),
      ).toBeInTheDocument()
      expect(list.querySelector('img[src="x"]')).toBeNull()
      expect(within(list).getByText('Ceci tuera cela.')).toBeInTheDocument()

      await user.click(screen.getByRole('button', { name: 'Load more' }))
      expect(await within(list).findByRole('link', { name: 'Ruy Blas' })).toBeInTheDocument()
      expect(queries.map((query) => query.get('cursor'))).toEqual([null, 'C2'])
      expect(screen.queryByRole('button', { name: 'Load more' })).not.toBeInTheDocument()
    })

    it('filters by type', async () => {
      serve()
      const queries = serveFeed({ '': { results: [], next: null } })
      const user = userEvent.setup()
      renderApp('/feed')

      expect(await screen.findByText(/Follow people to see/)).toBeInTheDocument()
      await user.click(screen.getByRole('button', { name: 'Films' }))
      await waitFor(() => expect(queries.at(-1)?.get('type')).toBe('film'))
      expect(screen.getByRole('button', { name: 'Films' })).toHaveAttribute('aria-pressed', 'true')
    })

    it('shows the error and retries', async () => {
      serve()
      // A 5xx is retried twice by the query client before the error shows.
      let failing = true
      server.use(
        http.get(`${API}/feed/`, () =>
          failing
            ? HttpResponse.json({ detail: 'Boom', code: 'error' }, { status: 500 })
            : HttpResponse.json({ results: [shared()], next: null }),
        ),
      )
      const user = userEvent.setup()
      renderApp('/feed')

      const retry = await screen.findByRole('button', { name: 'Try again' }, { timeout: 6000 })
      failing = false
      await user.click(retry)
      expect(await screen.findByRole('link', { name: 'Les Misérables' })).toBeInTheDocument()
    }, 10_000)
  })

  describe('Quick add (SOC-9)', () => {
    function servePut() {
      const bodies: Record<string, unknown>[] = []
      server.use(
        http.put(`${API}/entries/:id/`, async ({ request, params }) => {
          const body = (await request.json()) as Record<string, unknown>
          bodies.push(body)
          const work = makeWork({ id: String(body.work_id) })
          return HttpResponse.json(
            makeEntry({ ...body, id: String(params.id) } as Partial<Entry>, work),
          )
        }),
      )
      return bodies
    }

    it('adds "to read" in one gesture, with the default visibility, then shows my status', async () => {
      serve()
      serveFeed({ '': { results: [shared({}, makeWork({ id: 'w-1' }))], next: null } })
      const bodies = servePut()
      const user = userEvent.setup()
      renderApp('/feed')

      await user.click(await screen.findByRole('button', { name: '+ To read' }))
      const inList = await screen.findByRole('link', { name: 'In your list: To read' })
      expect(bodies).toEqual([
        expect.objectContaining({
          work_id: 'w-1',
          status: 'planned',
          finished_on: null,
          visibility: 'friends',
        }),
      ])
      // The list shows the entry as soon as it is saved, the message a moment later.
      expect(await screen.findByRole('status')).toHaveTextContent(
        'Added to your list: Les Misérables.',
      )
      const edit = screen.getByRole('link', { name: 'Edit' })
      expect(inList.getAttribute('href')).toMatch(/^\/entries\/[0-9a-f-]{36}$/)
      expect(edit).toHaveAttribute('href', `${inList.getAttribute('href')}/edit`)
    })

    it('adds "seen" from the menu, without an end date', async () => {
      serve()
      serveFeed({
        '': {
          results: [shared({}, makeWork({ id: 'w-2', type: 'film', title: 'M' }))],
          next: null,
        },
      })
      const bodies = servePut()
      const user = userEvent.setup()
      renderApp('/feed')

      const more = await screen.findByRole('button', { name: 'More choices' })
      expect(more).toHaveAttribute('aria-expanded', 'false')
      await user.click(more)
      await user.click(screen.getByRole('menuitem', { name: '+ Seen' }))
      expect(await screen.findByRole('link', { name: 'In your list: Seen' })).toBeInTheDocument()
      expect(bodies[0]).toMatchObject({ work_id: 'w-2', status: 'finished', finished_on: null })
    })

    it('shows my most recent entry on the work instead of the buttons', async () => {
      const work = makeWork({ id: 'w-3' })
      serve([
        makeEntry({ id: 'old', status: 'planned', created_at: '2026-01-01T00:00:00Z' }, work),
        makeEntry({ id: 'new', status: 'finished', created_at: '2026-06-01T00:00:00Z' }, work),
      ])
      serveFeed({ '': { results: [shared({}, work)], next: null } })
      renderApp('/feed')

      const link = await screen.findByRole('link', { name: 'In your list: Read' })
      expect(link).toHaveAttribute('href', '/entries/new')
      expect(screen.queryByRole('button', { name: '+ To read' })).not.toBeInTheDocument()
    })
  })

  describe('User page (SOC-4) and follow (SOC-1)', () => {
    it('shows the profile and entries by type, and follows', async () => {
      serve()
      const entryQueries: URLSearchParams[] = []
      let followed = 0
      server.use(
        http.get(`${API}/users/marie/`, () => HttpResponse.json(profile())),
        http.get(`${API}/users/marie/entries/`, ({ request }) => {
          entryQueries.push(new URL(request.url).searchParams)
          return HttpResponse.json({ results: [shared()], next: null })
        }),
        http.post(`${API}/users/marie/follow/`, () => {
          followed += 1
          return new HttpResponse(null, { status: 201 })
        }),
      )
      const user = userEvent.setup()
      renderApp('/users/marie')

      expect(await screen.findByRole('heading', { name: 'marie' })).toBeInTheDocument()
      expect(screen.getByText('0 friends · 1 follower · 2 following')).toBeInTheDocument()
      expect(screen.getByText('Lectrice')).toBeInTheDocument()
      expect(screen.getByRole('button', { name: 'All (4)' })).toBeInTheDocument()
      expect(await screen.findByRole('list', { name: 'Entries of marie' })).toBeInTheDocument()

      await user.click(screen.getByRole('button', { name: 'Books (3)' }))
      await waitFor(() => expect(entryQueries.at(-1)?.get('type')).toBe('book'))

      await user.click(screen.getByRole('button', { name: 'Follow' }))
      expect(await screen.findByRole('button', { name: 'Following' })).toHaveAttribute(
        'aria-pressed',
        'true',
      )
      expect(followed).toBe(1)
    })

    it('unfollows', async () => {
      serve()
      let unfollowed = 0
      server.use(
        http.get(`${API}/users/marie/`, () => HttpResponse.json(profile({ is_following: true }))),
        http.get(`${API}/users/marie/entries/`, () =>
          HttpResponse.json({ results: [], next: null }),
        ),
        http.delete(`${API}/users/marie/follow/`, () => {
          unfollowed += 1
          return new HttpResponse(null, { status: 204 })
        }),
      )
      const user = userEvent.setup()
      renderApp('/users/marie')

      await user.click(await screen.findByRole('button', { name: 'Following' }))
      expect(await screen.findByRole('button', { name: 'Follow' })).toBeInTheDocument()
      expect(unfollowed).toBe(1)
    })

    it('says when the user does not exist, and has no follow button on my own page', async () => {
      serve()
      server.use(
        http.get(`${API}/users/ghost/`, () =>
          HttpResponse.json({ detail: 'Not found.', code: 'not_found' }, { status: 404 }),
        ),
      )
      renderApp('/users/ghost')
      expect(
        await screen.findByRole('heading', { name: 'This user does not exist.' }),
      ).toBeInTheDocument()
    })

    it('shows my own page without follow or quick add', async () => {
      serve()
      server.use(
        http.get(`${API}/users/moi/`, () =>
          HttpResponse.json(profile({ pseudo: 'moi', is_me: true })),
        ),
        http.get(`${API}/users/moi/entries/`, () =>
          HttpResponse.json({
            results: [shared({ author: { pseudo: 'moi', avatar_url: null } })],
            next: null,
          }),
        ),
      )
      renderApp('/users/moi')
      expect(await screen.findByText('This is your profile, as others see it.')).toBeInTheDocument()
      await screen.findByRole('list', { name: 'Entries of moi' })
      expect(screen.queryByRole('button', { name: 'Follow' })).not.toBeInTheDocument()
      expect(screen.queryByRole('button', { name: '+ To read' })).not.toBeInTheDocument()
    })
  })

  it('finds people by pseudo once typing pauses, 2 characters at least', async () => {
    serve()
    const searched: string[] = []
    server.use(
      http.get(`${API}/users/`, ({ request }) => {
        searched.push(new URL(request.url).searchParams.get('q') ?? '')
        return HttpResponse.json([
          { pseudo: 'marie', bio: 'Lectrice', avatar_url: null, is_following: true },
        ])
      }),
    )
    const user = userEvent.setup()
    renderApp('/people')

    await user.type(await screen.findByLabelText('Pseudo'), 'm')
    await new Promise((resolve) => setTimeout(resolve, 500))
    expect(searched).toEqual([])
    await user.type(screen.getByLabelText('Pseudo'), 'a')
    const results = await screen.findByRole('list', { name: 'People found' })
    expect(within(results).getByRole('link', { name: /marie/ })).toHaveAttribute(
      'href',
      '/users/marie',
    )
    expect(within(results).getByRole('button', { name: 'Following' })).toBeInTheDocument()
    expect(searched).toEqual(['ma'])
  })

  describe('Work page (SOC-3)', () => {
    function workDetail(patch: Partial<WorkDetail> = {}): WorkDetail {
      return {
        ...makeWork({ id: 'w-9', title: 'Germinal', people: ['Émile Zola'] }),
        details: { publisher: 'Gallimard', isbn13: '9782070360246' },
        source: 'bnf',
        attribution: { source: 'BnF', license: 'Licence Ouverte Etalab 2.0', producer: null },
        stats: { entry_count: 3, rating_objective_avg: 3.67, rating_personal_avg: null },
        ...patch,
      } as WorkDetail
    }

    it('shows the work, the averages with one decimal, readers, shared entries and the source', async () => {
      serve()
      server.use(
        http.get(`${API}/works/w-9/`, () => HttpResponse.json(workDetail())),
        http.get(`${API}/works/w-9/entries/`, () =>
          HttpResponse.json({ results: [shared({ shared_note: 'Un choc.' })], next: null }),
        ),
      )
      renderApp('/works/w-9')

      expect(await screen.findByRole('heading', { name: 'Germinal' })).toBeInTheDocument()
      expect(screen.getByText('3 readers')).toBeInTheDocument()
      expect(screen.getByText('Objective rating: 3.7 / 5')).toBeInTheDocument()
      expect(screen.queryByText(/Personal rating:/)).not.toBeInTheDocument()
      expect(screen.getByText('Gallimard')).toBeInTheDocument()
      expect(screen.getByText(/Source: BnF/)).toHaveTextContent('Licence Ouverte Etalab 2.0')
      // Quick add in the header only (decision 24).
      expect(screen.getByRole('button', { name: '+ To read' })).toBeInTheDocument()
      expect(screen.getByRole('button', { name: '+ Read' })).toBeInTheDocument()
      const list = await screen.findByRole('list', { name: 'Shared entries' })
      expect(within(list).getByText('Un choc.')).toBeInTheDocument()
      expect(within(list).queryByRole('button')).not.toBeInTheDocument()
    })

    it('shares a link to the web app page', async () => {
      serve()
      server.use(
        http.get(`${API}/works/w-9/`, () => HttpResponse.json(workDetail())),
        http.get(`${API}/works/w-9/entries/`, () => HttpResponse.json({ results: [], next: null })),
      )
      const share = vi.fn().mockResolvedValue(undefined)
      Object.defineProperty(navigator, 'share', { value: share, configurable: true })
      const user = userEvent.setup()
      try {
        renderApp('/works/w-9')
        await user.click(await screen.findByRole('button', { name: 'Share' }))
        expect(share).toHaveBeenCalledWith({
          title: 'Germinal',
          url: `${window.location.origin}/works/w-9`,
        })
      } finally {
        delete (navigator as { share?: unknown }).share
      }
    })

    it('says when the work does not exist', async () => {
      serve()
      server.use(
        http.get(`${API}/works/nope/`, () =>
          HttpResponse.json({ detail: 'Not found.', code: 'not_found' }, { status: 404 }),
        ),
      )
      renderApp('/works/nope')
      expect(
        await screen.findByRole('heading', { name: 'This work does not exist.' }),
      ).toBeInTheDocument()
    })

    it('is linked from my entry', async () => {
      serve([makeEntry({ id: 'e-1' }, makeWork({ id: 'w-mine' }))])
      renderApp('/entries/e-1')
      expect(await screen.findByRole('link', { name: 'Work page' })).toHaveAttribute(
        'href',
        '/works/w-mine',
      )
    })
  })

  describe('Shared entry (screen 11)', () => {
    it('shows the entry', async () => {
      serve()
      server.use(
        http.get(`${API}/shared-entries/s-1/`, () =>
          HttpResponse.json(shared({ id: 's-1', shared_note: 'À relire.' })),
        ),
      )
      renderApp('/shared/s-1')
      expect(
        await screen.findByRole('heading', { name: 'Les Misérables, by marie' }),
      ).toBeInTheDocument()
      expect(screen.getByText('À relire.')).toBeInTheDocument()
      expect(screen.getByRole('link', { name: 'Work page' })).toBeInTheDocument()
    })

    it('says the same thing for a hidden and a missing entry', async () => {
      serve()
      server.use(
        http.get(`${API}/shared-entries/s-2/`, () =>
          HttpResponse.json({ detail: 'Not found.', code: 'not_found' }, { status: 404 }),
        ),
      )
      renderApp('/shared/s-2')
      expect(
        await screen.findByRole('heading', { name: 'This entry is not available.' }),
      ).toBeInTheDocument()
    })
  })
})
