import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../../auth/session'
import i18n from '../../i18n'
import type { PublicProfile } from '../../social/api'
import { fakeJwt } from '../../test/jwt'
import { renderApp } from '../../test/render'
import { API, server } from '../../test/server'

/** SOC-11 on a fake server: me ("moi"), the friends, the requests sent and received. */
function serve({
  friends = [] as string[],
  received = [] as string[],
  sent = [] as string[],
  tooSoon = [] as string[],
} = {}) {
  const state = {
    friends: new Set(friends),
    sent: new Set(sent),
    received: received.map((pseudo, index) => ({ id: index + 1, pseudo })),
    calls: [] as string[],
  }
  const profile = (pseudo: string): PublicProfile => {
    const isMe = pseudo === 'moi'
    return {
      pseudo,
      bio: '',
      avatar_url: null,
      // Friends follow each other (decision 34).
      is_following: state.friends.has(pseudo),
      date_joined: '2026-03-01T10:00:00Z',
      is_me: isMe,
      followers_count: 0,
      following_count: 0,
      entry_counts: { book: 0, film: 0, series: 0, video: 0 },
      is_blocked: false,
      friends_count: isMe ? state.friends.size : 0,
      is_friend: state.friends.has(pseudo),
      friend_request: state.sent.has(pseudo)
        ? 'sent'
        : state.received.some((r) => r.pseudo === pseudo)
          ? 'received'
          : 'none',
    }
  }
  const answer = (id: number, accept: boolean) => {
    const request = state.received.find((r) => r.id === id)
    if (!request) return HttpResponse.json({ detail: 'Not found.' }, { status: 404 })
    state.received = state.received.filter((r) => r.id !== id)
    if (accept) state.friends.add(request.pseudo)
    return new HttpResponse(null, { status: 204 })
  }
  server.use(
    http.post(`${API}/auth/token/refresh/`, () =>
      HttpResponse.json({ access: fakeJwt(900), refresh: 'r2' }),
    ),
    http.get(`${API}/entries/`, () => HttpResponse.json({ results: [], cursor: 'T1', next: null })),
    http.get(`${API}/me/`, () =>
      HttpResponse.json({ pseudo: 'moi', default_visibility: 'friends', language: 'en' }),
    ),
    http.get(`${API}/users/:pseudo/`, ({ params }) =>
      HttpResponse.json(profile(params.pseudo as string)),
    ),
    http.get(`${API}/users/:pseudo/entries/`, () => HttpResponse.json({ results: [], next: null })),
    http.post(`${API}/users/:pseudo/friend/`, ({ params }) => {
      const pseudo = params.pseudo as string
      state.calls.push(`ask:${pseudo}`)
      if (tooSoon.includes(pseudo)) {
        return HttpResponse.json(
          {
            detail: 'You cannot send a new friend request to this account yet.',
            code: 'too_soon',
          },
          { status: 400 },
        )
      }
      const theirs = state.received.find((r) => r.pseudo === pseudo)
      if (theirs) {
        state.received = state.received.filter((r) => r !== theirs)
        state.friends.add(pseudo)
        return HttpResponse.json({ state: 'friends' }, { status: 201 })
      }
      state.sent.add(pseudo)
      return HttpResponse.json({ state: 'sent' }, { status: 201 })
    }),
    http.delete(`${API}/users/:pseudo/friend/`, ({ params, request }) => {
      const pseudo = params.pseudo as string
      state.sent.delete(pseudo)
      if (new URL(request.url).searchParams.get('cancel') === 'request') {
        // Cancel only: a friendship accepted meanwhile stays.
        state.calls.push(`cancel:${pseudo}`)
        return HttpResponse.json({ state: state.friends.has(pseudo) ? 'friends' : 'none' })
      }
      state.calls.push(`remove:${pseudo}`)
      state.friends.delete(pseudo)
      return new HttpResponse(null, { status: 204 })
    }),
    http.get(`${API}/me/friend-requests/`, () =>
      HttpResponse.json(
        state.received.map((r) => ({
          id: r.id,
          sender: { pseudo: r.pseudo, avatar_url: null },
          created_at: '2026-12-30T10:00:00Z',
        })),
      ),
    ),
    http.get(`${API}/me/friend-requests/count/`, () =>
      HttpResponse.json({ pending: state.received.length }),
    ),
    http.post(`${API}/friend-requests/:id/accept/`, ({ params }) =>
      answer(Number(params.id), true),
    ),
    http.post(`${API}/friend-requests/:id/decline/`, ({ params }) =>
      answer(Number(params.id), false),
    ),
    http.get(`${API}/me/friends/`, () =>
      HttpResponse.json(
        [...state.friends].map((pseudo) => ({
          pseudo,
          avatar_url: null,
          already_recommended: false,
        })),
      ),
    ),
  )
  return state
}

describe('Friends (SOC-11)', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  it('sends a request from the user page, then cancels it', async () => {
    const state = serve()
    const user = userEvent.setup()
    renderApp('/users/marie')

    await user.click(await screen.findByRole('button', { name: 'Add as friend' }))
    const sent = await screen.findByRole('button', { name: 'Request sent, cancel the request' })
    expect(state.sent.has('marie')).toBe(true)

    await user.click(sent)
    expect(await screen.findByRole('button', { name: 'Add as friend' })).toBeInTheDocument()
    expect(state.calls).toEqual(['ask:marie', 'cancel:marie'])
  })

  it('never ends a friendship accepted meanwhile when I cancel my request', async () => {
    const state = serve({ sent: ['marie'] })
    const user = userEvent.setup()
    renderApp('/users/marie')

    const sent = await screen.findByRole('button', { name: 'Request sent, cancel the request' })
    state.friends.add('marie') // she accepted after my page was read
    await user.click(sent)
    expect(await screen.findByRole('button', { name: 'Friends' })).toBeInTheDocument()
    expect(state.calls).toEqual(['cancel:marie'])
    expect(state.friends.has('marie')).toBe(true)
  })

  it('says why a new request is refused too soon after a decline', async () => {
    serve({ tooSoon: ['marie'] })
    const user = userEvent.setup()
    renderApp('/users/marie')

    await user.click(await screen.findByRole('button', { name: 'Add as friend' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'You cannot send a new friend request to this account yet.',
    )
    expect(screen.getByRole('button', { name: 'Add as friend' })).toBeInTheDocument()
  })

  it('accepts their request from their page, and the badge follows', async () => {
    const state = serve({ received: ['marie'] })
    const user = userEvent.setup()
    renderApp('/users/marie')

    expect(
      await screen.findByRole('link', { name: 'Profile, 1 friend request waiting' }),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Follow' })).toBeInTheDocument()
    await user.click(await screen.findByRole('button', { name: 'Accept as friend' }))
    expect(await screen.findByRole('button', { name: 'Friends' })).toBeInTheDocument()
    expect(state.friends.has('marie')).toBe(true)
    // We now follow each other: the Follow button reads the profile again.
    expect(await screen.findByRole('button', { name: 'Following' })).toBeInTheDocument()
    expect(await screen.findByRole('link', { name: 'Profile' })).toBeInTheDocument()
  })

  it('ends a friendship only after a confirmation', async () => {
    const state = serve({ friends: ['marie'] })
    const user = userEvent.setup()
    renderApp('/users/marie')

    await user.click(await screen.findByRole('button', { name: 'Friends' }))
    const confirm = screen.getByRole('group', { name: 'End the friendship?' })
    await user.click(within(confirm).getByRole('button', { name: 'Cancel' }))
    expect(state.calls).toEqual([])

    await user.click(screen.getByRole('button', { name: 'Friends' }))
    await user.click(screen.getByRole('button', { name: 'End the friendship' }))
    expect(await screen.findByRole('button', { name: 'Add as friend' })).toBeInTheDocument()
    expect(state.calls).toEqual(['remove:marie'])
    expect(state.friends.has('marie')).toBe(false)
  })

  it('answers the requests received from my profile', async () => {
    const state = serve({ received: ['marie', 'paul', 'zoe'] })
    const user = userEvent.setup()
    renderApp('/profile')

    await user.click(
      await screen.findByRole('link', { name: 'Friend requests, 3 friend requests waiting' }),
    )
    const list = await screen.findByRole('list', { name: 'Friend requests' })
    expect(within(list).getByRole('link', { name: /marie/ })).toHaveAttribute(
      'href',
      '/users/marie',
    )

    await user.click(screen.getByRole('button', { name: "Accept marie's request" }))
    await waitFor(() => expect(screen.queryByText('marie')).not.toBeInTheDocument())
    await user.click(screen.getByRole('button', { name: "Decline paul's request" }))
    await waitFor(() => expect(screen.queryByText('paul')).not.toBeInTheDocument())

    // zoe's request was answered elsewhere: the 404 just removes it, without an error.
    state.received = []
    await user.click(screen.getByRole('button', { name: "Accept zoe's request" }))
    expect(await screen.findByText('No friend request.')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect([...state.friends]).toEqual(['marie'])
    expect(await screen.findByRole('link', { name: 'Profile' })).toBeInTheDocument()
  })

  it('lists my friends from their count on my profile', async () => {
    serve({ friends: ['marie', 'paul'] })
    const user = userEvent.setup()
    renderApp('/profile')

    await user.click(await screen.findByRole('link', { name: '2 friends' }))
    const list = await screen.findByRole('list', { name: 'Friends' })
    expect(within(list).getByRole('link', { name: /paul/ })).toHaveAttribute('href', '/users/paul')
    // No follow button: the friendship is ended from their page.
    expect(within(list).queryByRole('button')).not.toBeInTheDocument()
  })

  it('says when I have no friend request', async () => {
    serve()
    renderApp('/profile/friend-requests')
    expect(await screen.findByText('No friend request.')).toBeInTheDocument()
  })
})
