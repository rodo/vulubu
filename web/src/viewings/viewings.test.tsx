import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../auth/session'
import type { Entry } from '../entries/types'
import i18n from '../i18n'
import type { WorkDetail } from '../social/api'
import { makeEntry, makeWork } from '../test/fixtures'
import { fakeJwt } from '../test/jwt'
import { renderApp } from '../test/render'
import { API, server } from '../test/server'
import type { Viewing } from './api'

const film = makeWork({ id: 'w-film', type: 'film', title: 'Alien', people: ['Ridley Scott'] })

function workDetail(patch: Partial<WorkDetail> = {}): WorkDetail {
  return {
    ...film,
    stats: { entry_count: 0, rating_objective_avg: null, rating_personal_avg: null },
    ...patch,
  } as WorkDetail
}

function viewing(patch: Partial<Viewing> = {}): Viewing {
  return {
    id: crypto.randomUUID(),
    author: { pseudo: 'ana', avatar_url: null },
    platform: 'netflix',
    created_at: '2026-12-12T10:00:00Z',
    is_mine: false,
    is_friend: true,
    ...patch,
  }
}

function serve(entries: Entry[] = []) {
  server.use(
    http.post(`${API}/auth/token/refresh/`, () =>
      HttpResponse.json({ access: fakeJwt(900), refresh: 'r2' }),
    ),
    http.get(`${API}/entries/`, () =>
      HttpResponse.json({ results: entries, cursor: 'T1', next: null }),
    ),
    http.get(`${API}/me/`, () =>
      HttpResponse.json({ pseudo: 'moi', default_visibility: 'friends' }),
    ),
  )
}

describe('Viewings (issue #139)', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  it('shows the latest viewings on a film, adds mine and deletes it', async () => {
    serve()
    let viewings: Viewing[] = [viewing()]
    const puts: { id: string; body: unknown }[] = []
    server.use(
      http.get(`${API}/works/w-film/`, () => HttpResponse.json(workDetail())),
      http.get(`${API}/works/w-film/entries/`, () =>
        HttpResponse.json({ results: [], next: null }),
      ),
      http.get(`${API}/works/w-film/viewings/`, () => HttpResponse.json(viewings)),
      http.put(`${API}/viewings/:id/`, async ({ request, params }) => {
        const body = (await request.json()) as { work_id: string; platform: Viewing['platform'] }
        puts.push({ id: String(params.id), body })
        viewings = [
          viewing({
            id: String(params.id),
            author: { pseudo: 'moi', avatar_url: null },
            platform: body.platform,
            is_mine: true,
            is_friend: false,
          }),
          ...viewings,
        ]
        return HttpResponse.json(
          { id: params.id, ...body, created_at: '2026-12-30T10:00:00Z' },
          { status: 201 },
        )
      }),
      http.delete(`${API}/viewings/:id/`, ({ params }) => {
        viewings = viewings.filter((v) => v.id !== params.id)
        return new HttpResponse(null, { status: 204 })
      }),
    )
    const user = userEvent.setup()
    renderApp('/works/w-film')

    const section = await screen.findByRole('region', { name: 'Latest viewings' })
    expect(await within(section).findByText(/· Netflix · Dec 12, 2026/)).toBeInTheDocument()
    expect(within(section).getByRole('link', { name: 'ana' })).toHaveAttribute('href', '/users/ana')
    expect(within(section).queryByRole('button', { name: 'Delete' })).not.toBeInTheDocument()

    await user.selectOptions(within(section).getByLabelText('Watched on…'), 'arte')
    await user.click(within(section).getByRole('button', { name: 'Add' }))
    expect(await within(section).findByText(/^You · arte\.tv/)).toBeInTheDocument()
    expect(puts).toEqual([
      { id: expect.any(String), body: { work_id: 'w-film', platform: 'arte' } },
    ])

    await user.click(within(section).getByRole('button', { name: 'Delete' }))
    await vi.waitFor(() => expect(within(section).queryByText(/^You ·/)).not.toBeInTheDocument())
  })

  it('has no viewings on a book', async () => {
    serve()
    const book = makeWork({ id: 'w-book' })
    server.use(
      http.get(`${API}/works/w-book/`, () =>
        HttpResponse.json({ ...workDetail(), ...book, stats: workDetail().stats }),
      ),
      http.get(`${API}/works/w-book/entries/`, () =>
        HttpResponse.json({ results: [], next: null }),
      ),
    )
    renderApp('/works/w-book')
    expect(await screen.findByRole('heading', { name: 'Les Misérables' })).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Latest viewings' })).not.toBeInTheDocument()
  })

  it('offers a platform with the streaming medium and adds a viewing on save', async () => {
    const entry = makeEntry({ id: 'e-film', status: 'finished' }, film)
    serve([entry])
    const viewingBodies: unknown[] = []
    let entryBody: Record<string, unknown> = {}
    server.use(
      http.put(`${API}/viewings/:id/`, async ({ request, params }) => {
        const body = await request.json()
        viewingBodies.push(body)
        return HttpResponse.json({
          id: params.id,
          ...(body as object),
          created_at: '2026-12-30T10:00:00Z',
        })
      }),
      http.put(`${API}/entries/e-film/`, async ({ request }) => {
        entryBody = (await request.json()) as Record<string, unknown>
        return HttpResponse.json({ ...entry, ...entryBody })
      }),
    )
    const user = userEvent.setup()
    const { router } = renderApp('/entries/e-film/edit')
    await screen.findByRole('heading', { name: 'Edit: Alien' })
    expect(screen.queryByLabelText(/^Platform/)).not.toBeInTheDocument()
    await user.selectOptions(screen.getByLabelText('Medium'), 'streaming')
    await user.selectOptions(screen.getByLabelText(/^Platform/), 'mubi')
    // Another medium clears it; back to streaming, it is empty.
    await user.selectOptions(screen.getByLabelText('Medium'), 'tv')
    expect(screen.queryByLabelText(/^Platform/)).not.toBeInTheDocument()
    await user.selectOptions(screen.getByLabelText('Medium'), 'streaming')
    expect(screen.getByLabelText(/^Platform/)).toHaveValue('')
    await user.selectOptions(screen.getByLabelText(/^Platform/), 'netflix')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    await vi.waitFor(() => expect(router.state.location.pathname).toBe('/entries/e-film'))
    expect(viewingBodies).toEqual([{ work_id: 'w-film', platform: 'netflix' }])
    expect(entryBody.medium).toBe('streaming')
    expect(entryBody).not.toHaveProperty('platform')
  })

  it('shows the medium and my latest viewing on my entry', async () => {
    serve([
      makeEntry(
        { id: 'e-film', status: 'finished', medium: 'streaming', latest_viewing: 'netflix' },
        film,
      ),
    ])
    renderApp('/entries/e-film')
    expect(await screen.findByText('Streaming · Netflix')).toBeInTheDocument()
  })

  it("shows where the author watched it on someone's entry", async () => {
    serve()
    const entry = {
      ...makeEntry({ id: 's-1', status: 'finished', medium: 'streaming' }, film),
      author: { pseudo: 'ana', avatar_url: null },
      latest_viewing: 'canal_plus',
    }
    server.use(http.get(`${API}/shared-entries/s-1/`, () => HttpResponse.json(entry)))
    renderApp('/shared/s-1')
    expect(await screen.findByText('Seen on: Streaming · Canal+')).toBeInTheDocument()
  })
})
