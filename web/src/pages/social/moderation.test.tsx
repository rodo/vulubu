import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../../auth/session'
import type { Entry, Work } from '../../entries/types'
import i18n from '../../i18n'
import type { PublicProfile, SharedEntry } from '../../social/api'
import type { Recommendation } from '../../social/moderation'
import { makeEntry, makeWork } from '../../test/fixtures'
import { fakeJwt } from '../../test/jwt'
import { renderApp } from '../../test/render'
import { API, server } from '../../test/server'

function recommendation(
  patch: Partial<Recommendation> = {},
  work: Work = makeWork(),
): Recommendation {
  return {
    id: 7,
    sender: { pseudo: 'marie', avatar_url: null },
    work,
    message: '',
    created_at: '2026-12-28T10:00:00Z',
    ...patch,
  }
}

function profile(patch: Partial<PublicProfile> = {}): PublicProfile {
  return {
    pseudo: 'marie',
    bio: '',
    avatar_url: null,
    is_following: true,
    date_joined: '2026-03-01T10:00:00Z',
    is_me: false,
    followers_count: 1,
    following_count: 1,
    entry_counts: { book: 0, film: 0, series: 0, video: 0 },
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

/** Records the body of each report. */
function serveReports() {
  const reports: Record<string, unknown>[] = []
  server.use(
    http.post(`${API}/reports/`, async ({ request }) => {
      reports.push((await request.json()) as Record<string, unknown>)
      return new HttpResponse(null, { status: 201 })
    }),
  )
  return reports
}

describe('Recommendations, block and report', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  it('counts the pending recommendations on the Feed tab and the inbox link', async () => {
    serve()
    server.use(
      http.get(`${API}/recommendations/count/`, () => HttpResponse.json({ pending: 2 })),
      http.get(`${API}/feed/`, () => HttpResponse.json({ results: [], next: null })),
    )
    renderApp('/feed')

    const nav = await screen.findByRole('navigation', { name: 'Main menu' })
    expect(
      await within(nav).findByRole('link', { name: 'Feed, 2 recommendations waiting' }),
    ).toHaveAttribute('href', '/feed')
    expect(
      screen.getByRole('link', { name: 'Recommendations, 2 recommendations waiting' }),
    ).toHaveAttribute('href', '/inbox')
  })

  describe('Inbox (screen 13)', () => {
    it('declines a recommendation; its message is plain text', async () => {
      serve()
      let declined = false
      server.use(
        http.get(`${API}/recommendations/`, () =>
          HttpResponse.json(declined ? [] : [recommendation({ message: '<i>Lis-le</i>' })]),
        ),
        http.post(`${API}/recommendations/7/decline/`, () => {
          declined = true
          return new HttpResponse(null, { status: 204 })
        }),
      )
      const user = userEvent.setup()
      renderApp('/inbox')

      const list = await screen.findByRole('list', { name: 'Recommendations' })
      expect(within(list).getByText('<i>Lis-le</i>')).toBeInTheDocument()
      expect(within(list).getByRole('link', { name: 'marie' })).toHaveAttribute(
        'href',
        '/users/marie',
      )
      await user.click(within(list).getByRole('button', { name: 'Decline' }))
      expect(await screen.findByText(/No recommendation waiting/)).toBeInTheDocument()
    })

    it('accepts by opening the form of a new entry on the work', async () => {
      serve()
      server.use(
        http.get(`${API}/recommendations/`, () =>
          HttpResponse.json([recommendation({}, makeWork({ id: 'w-r', title: 'Germinal' }))]),
        ),
      )
      const user = userEvent.setup()
      const { router } = renderApp('/inbox')

      await user.click(await screen.findByRole('button', { name: 'Accept' }))
      expect(
        await screen.findByRole('heading', { name: 'New entry: Germinal' }),
      ).toBeInTheDocument()
      expect(router.state.location.search).toBe('?work=w-r')
    })

    it('with the work already in my list, OK accepts it without a second entry', async () => {
      const work = makeWork({ id: 'w-mine' })
      serve([makeEntry({ id: 'e-mine', status: 'finished' }, work)])
      let accepted = 0
      server.use(
        http.get(`${API}/recommendations/`, () => HttpResponse.json([recommendation({}, work)])),
        http.post(`${API}/recommendations/7/accept/`, () => {
          accepted += 1
          return new HttpResponse(null, { status: 204 })
        }),
      )
      const user = userEvent.setup()
      renderApp('/inbox')

      expect(await screen.findByRole('link', { name: 'In your list: Read' })).toHaveAttribute(
        'href',
        '/entries/e-mine',
      )
      expect(screen.queryByRole('button', { name: 'Accept' })).not.toBeInTheDocument()
      await user.click(screen.getByRole('button', { name: 'OK' }))
      await waitFor(() => expect(accepted).toBe(1))
    })

    it('reports the recommendation and blocks its sender from the menu', async () => {
      serve()
      const reports = serveReports()
      let blocked = 0
      server.use(
        http.get(`${API}/recommendations/`, () =>
          HttpResponse.json(blocked ? [] : [recommendation()]),
        ),
        http.post(`${API}/users/marie/block/`, () => {
          blocked += 1
          return new HttpResponse(null, { status: 201 })
        }),
      )
      const user = userEvent.setup()
      renderApp('/inbox')

      const more = await screen.findByRole('button', { name: 'More' })
      expect(more).toHaveAttribute('aria-expanded', 'false')
      await user.click(more)
      await user.click(screen.getByRole('button', { name: 'Report this recommendation' }))
      const form = screen.getByRole('form', { name: 'Report this recommendation' })
      const send = within(form).getByRole('button', { name: 'Send the report' })
      expect(send).toBeDisabled()
      await user.click(within(form).getByRole('radio', { name: 'Spam' }))
      await user.type(within(form).getByLabelText('Comment (optional)'), 'Pub')
      await user.click(send)
      expect(await screen.findByText('Thank you, the report was sent.')).toBeInTheDocument()
      expect(reports).toEqual([{ recommendation_id: 7, reason: 'spam', comment: 'Pub' }])

      await user.click(screen.getByRole('button', { name: 'Block marie' }))
      const confirm = screen.getByRole('group', { name: 'Block marie' })
      expect(confirm).toHaveTextContent('You will stop following each other')
      await user.click(within(confirm).getByRole('button', { name: 'Block' }))
      expect(await screen.findByText(/No recommendation waiting/)).toBeInTheDocument()
      expect(blocked).toBe(1)
    })
  })

  describe('Recommend (screen 12)', () => {
    function serveWork() {
      server.use(
        http.get(`${API}/works/w-9/`, () =>
          HttpResponse.json({
            ...makeWork({ id: 'w-9', title: 'Germinal' }),
            stats: { entry_count: 0, rating_objective_avg: null, rating_personal_avg: null },
          }),
        ),
      )
    }

    it('sends to the mutual follows ticked, those already recommended greyed out', async () => {
      serve()
      serveWork()
      let body: Record<string, unknown> | null = null
      const friendQueries: string[] = []
      server.use(
        http.get(`${API}/me/friends/`, ({ request }) => {
          friendQueries.push(new URL(request.url).searchParams.get('work') ?? '')
          return HttpResponse.json([
            { pseudo: 'marie', avatar_url: null, already_recommended: false },
            { pseudo: 'paul', avatar_url: null, already_recommended: true },
            { pseudo: 'zoe', avatar_url: null, already_recommended: false },
          ])
        }),
        http.post(`${API}/recommendations/`, async ({ request }) => {
          body = (await request.json()) as Record<string, unknown>
          return HttpResponse.json({ sent: 2 }, { status: 201 })
        }),
      )
      const user = userEvent.setup()
      renderApp('/works/w-9/recommend')

      expect(await screen.findByRole('heading', { name: 'Recommend Germinal' })).toBeInTheDocument()
      expect(await screen.findByRole('checkbox', { name: /paul/ })).toBeDisabled()
      expect(screen.getByText(/Already recommended/)).toBeInTheDocument()
      const send = screen.getByRole('button', { name: 'Send' })
      expect(send).toBeDisabled()
      await user.click(screen.getByRole('checkbox', { name: /marie/ }))
      await user.click(screen.getByRole('checkbox', { name: /zoe/ }))
      await user.type(screen.getByLabelText('Message (optional)'), 'Un classique')
      expect(screen.getByText('268 characters left')).toBeInTheDocument()
      expect(screen.getByLabelText('Message (optional)')).toHaveAttribute('maxlength', '280')
      await user.click(send)

      expect(await screen.findByText('Recommendation sent to 2 people.')).toBeInTheDocument()
      expect(body).toEqual({
        work_id: 'w-9',
        recipients: ['marie', 'zoe'],
        message: 'Un classique',
      })
      expect(friendQueries[0]).toBe('w-9')
    })

    it('shows the message of the server when it refuses', async () => {
      serve()
      serveWork()
      server.use(
        http.get(`${API}/me/friends/`, () =>
          HttpResponse.json([{ pseudo: 'marie', avatar_url: null, already_recommended: false }]),
        ),
        http.post(`${API}/recommendations/`, () =>
          HttpResponse.json(
            {
              detail: 'You have sent too many recommendations today, try again tomorrow.',
              code: 'daily_limit',
            },
            { status: 400 },
          ),
        ),
      )
      const user = userEvent.setup()
      renderApp('/works/w-9/recommend')

      await user.click(await screen.findByRole('checkbox', { name: /marie/ }))
      await user.click(screen.getByRole('button', { name: 'Send' }))
      expect(await screen.findByRole('alert')).toHaveTextContent('too many recommendations today')
    })

    it('explains when there is nobody to recommend to', async () => {
      serve()
      serveWork()
      server.use(http.get(`${API}/me/friends/`, () => HttpResponse.json([])))
      renderApp('/works/w-9/recommend')
      expect(
        await screen.findByText(/only recommend a work to people you follow who follow you back/),
      ).toBeInTheDocument()
    })

    it('is linked from the work page and from my entry', async () => {
      serve([makeEntry({ id: 'e-1' }, makeWork({ id: 'w-1' }))])
      renderApp('/entries/e-1')
      expect(await screen.findByRole('link', { name: 'Recommend' })).toHaveAttribute(
        'href',
        '/works/w-1/recommend',
      )
    })
  })

  describe('User page (SOC-8)', () => {
    it('blocks after a confirmation, then offers to unblock', async () => {
      serve()
      let blocked = false
      server.use(
        http.get(`${API}/users/marie/`, () =>
          HttpResponse.json(profile(blocked ? { is_blocked: true, is_following: false } : {})),
        ),
        http.get(`${API}/users/marie/entries/`, () =>
          HttpResponse.json({ results: [], next: null }),
        ),
        http.post(`${API}/users/marie/block/`, () => {
          blocked = true
          return new HttpResponse(null, { status: 201 })
        }),
        http.delete(`${API}/users/marie/block/`, () => {
          blocked = false
          return new HttpResponse(null, { status: 204 })
        }),
      )
      const user = userEvent.setup()
      renderApp('/users/marie')

      await user.click(await screen.findByRole('button', { name: 'Block marie' }))
      await user.click(
        within(screen.getByRole('group', { name: 'Block marie' })).getByRole('button', {
          name: 'Block',
        }),
      )
      expect(await screen.findByText('You blocked this account.')).toBeInTheDocument()
      expect(screen.queryByRole('button', { name: 'Following' })).not.toBeInTheDocument()

      await user.click(screen.getByRole('button', { name: 'Unblock' }))
      expect(await screen.findByRole('button', { name: 'Following' })).toBeInTheDocument()
    })

    it('reports the account', async () => {
      serve()
      const reports = serveReports()
      server.use(
        http.get(`${API}/users/marie/`, () => HttpResponse.json(profile())),
        http.get(`${API}/users/marie/entries/`, () =>
          HttpResponse.json({ results: [], next: null }),
        ),
      )
      const user = userEvent.setup()
      renderApp('/users/marie')

      await user.click(await screen.findByRole('button', { name: 'Report this account' }))
      await user.click(screen.getByRole('radio', { name: 'Abuse or harassment' }))
      await user.click(screen.getByRole('button', { name: 'Send the report' }))
      expect(await screen.findByText('Thank you, the report was sent.')).toBeInTheDocument()
      expect(reports).toEqual([{ pseudo: 'marie', reason: 'abuse', comment: '' }])
    })
  })

  it('reports wrong information on a book, with what is wrong (OEU-10)', async () => {
    serve()
    const reports = serveReports()
    server.use(
      http.get(`${API}/works/w-b/`, () =>
        HttpResponse.json({
          ...makeWork({ id: 'w-b', title: 'Germinal' }),
          details: { publisher: 'Galimard' },
          stats: { entry_count: 0, rating_objective_avg: null, rating_personal_avg: null },
        }),
      ),
      http.get(`${API}/works/w-b/entries/`, () => HttpResponse.json({ results: [], next: null })),
    )
    const user = userEvent.setup()
    renderApp('/works/w-b')

    expect(await screen.findByRole('link', { name: 'Recommend' })).toHaveAttribute(
      'href',
      '/works/w-b/recommend',
    )
    await user.click(screen.getByRole('button', { name: 'Report wrong information' }))
    const form = screen.getByRole('form', { name: 'Report wrong information' })
    expect(within(form).queryByRole('radio')).not.toBeInTheDocument()
    const send = within(form).getByRole('button', { name: 'Send the report' })
    expect(send).toBeDisabled()
    await user.type(
      within(form).getByLabelText('What is wrong? (publisher, collection…)'),
      'Gallimard',
    )
    await user.click(send)
    expect(await screen.findByText('Thank you, the report was sent.')).toBeInTheDocument()
    expect(reports).toEqual([{ work_id: 'w-b', reason: 'wrong_info', comment: 'Gallimard' }])
  })

  describe('Shared entry (decision 25)', () => {
    function sharedBy(pseudo: string): SharedEntry {
      const work = makeWork()
      return {
        id: 's-1',
        author: { pseudo, avatar_url: null },
        work,
        work_type: work.type,
        finished_on: null,
        status: 'finished',
        rating_objective: null,
        rating_personal: null,
        shared_note: 'Spoiler !',
        quote: '',
        visibility: 'public',
        book_format: null,
        medium: null,
        language_version: null,
        seasons_watched: null,
        performance_id: null,
        created_at: '2026-12-20T10:00:00Z',
      }
    }

    it('reports the entry of someone else from its screen', async () => {
      serve()
      const reports = serveReports()
      server.use(http.get(`${API}/shared-entries/s-1/`, () => HttpResponse.json(sharedBy('marie'))))
      const user = userEvent.setup()
      renderApp('/shared/s-1')

      await user.click(await screen.findByRole('button', { name: 'Report this entry' }))
      await user.click(screen.getByRole('radio', { name: 'Spoiler' }))
      await user.click(screen.getByRole('button', { name: 'Send the report' }))
      expect(await screen.findByText('Thank you, the report was sent.')).toBeInTheDocument()
      expect(reports).toEqual([{ entry_id: 's-1', reason: 'spoiler', comment: '' }])
    })

    it('has no report button on my own entry', async () => {
      serve()
      server.use(http.get(`${API}/shared-entries/s-1/`, () => HttpResponse.json(sharedBy('Moi'))))
      renderApp('/shared/s-1')
      expect(await screen.findByText('Spoiler !')).toBeInTheDocument()
      await waitFor(() =>
        expect(screen.queryByRole('button', { name: 'Report this entry' })).not.toBeInTheDocument(),
      )
    })
  })
})
