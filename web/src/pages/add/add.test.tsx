import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../../auth/session'
import type { Entry } from '../../entries/types'
import i18n from '../../i18n'
import { makeEntry, makeWork } from '../../test/fixtures'
import { fakeJwt } from '../../test/jwt'
import { renderApp } from '../../test/render'
import { API, server } from '../../test/server'
import type { Candidate, LookupResult } from '../../works/api'

function candidate(patch: Partial<Candidate> = {}): Candidate {
  return {
    type: 'book',
    provider: 'openlibrary',
    external_id: 'OL1W',
    title: 'Notre-Dame de Paris',
    original_title: null,
    year: 1831,
    people: ['Victor Hugo'],
    details: {},
    artwork_url: null,
    work_id: null,
    synopsis: '',
    performances: [],
    contact_name: null,
    attribution: null,
    ...patch,
  }
}

function lookupResult(patch: Partial<LookupResult> = {}): LookupResult {
  return { local: [], external: [], provider: null, providers_failed: false, ...patch }
}

/** The session, my entries and my profile; each test adds its own routes. */
function serve(entries: Entry[] = []) {
  server.use(
    http.post(`${API}/auth/token/refresh/`, () =>
      HttpResponse.json({ access: fakeJwt(900), refresh: 'r2' }),
    ),
    // As the server: with `since`, only what changed after the cursor (nothing here).
    http.get(`${API}/entries/`, ({ request }) =>
      HttpResponse.json({
        results: new URL(request.url).searchParams.has('since') ? [] : entries,
        cursor: 'T1',
        next: null,
      }),
    ),
    http.get(`${API}/me/`, () => HttpResponse.json({ default_visibility: 'followers' })),
  )
}

/** Records the query of each `works/lookup` call and answers with `answer`. */
function serveLookup(answer: (query: URLSearchParams) => Response) {
  const queries: URLSearchParams[] = []
  server.use(
    http.get(`${API}/works/lookup/`, ({ request }) => {
      const query = new URL(request.url).searchParams
      queries.push(query)
      return answer(query)
    }),
  )
  return queries
}

describe('Add a work', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  it('searches a book once typing pauses, then creates the entry of a provider result', async () => {
    const hugo = makeWork({ id: 'w-mis', title: 'Les Misérables' })
    serve([makeEntry({ id: 'e-mis' }, hugo)])
    const queries = serveLookup(() =>
      HttpResponse.json(
        lookupResult({
          local: [hugo],
          external: [candidate(), candidate({ external_id: 'OL2W', work_id: 'w-mis' })],
          provider: 'Open Library',
        }),
      ),
    )
    const created = makeWork({ id: 'w-notre', title: 'Notre-Dame de Paris', year: 1831 })
    let workBody: unknown = null
    let entryBody: Record<string, unknown> = {}
    let entryId = ''
    server.use(
      http.post(`${API}/works/`, async ({ request }) => {
        workBody = await request.json()
        return HttpResponse.json(created, { status: 201 })
      }),
      http.put(`${API}/entries/:id/`, async ({ request, params }) => {
        entryId = String(params.id)
        entryBody = (await request.json()) as Record<string, unknown>
        return HttpResponse.json(
          makeEntry({ ...entryBody, id: entryId } as Partial<Entry>, created),
        )
      }),
    )
    const user = userEvent.setup()
    const { router } = renderApp('/add')

    await user.type(await screen.findByLabelText('Title'), 'Hugo')
    await user.type(screen.getByLabelText('Author (optional)'), 'Victor')
    const results = await screen.findByRole('region', { name: 'Results' }, { timeout: 3000 })
    expect(queries).toHaveLength(1) // one request once typing paused, not one per key
    expect(Object.fromEntries(queries[0]!)).toEqual({ type: 'book', q: 'Hugo', author: 'Victor' })
    // The provider result already catalogued is listed once, as the local work.
    const items = within(results).getAllByRole('button')
    expect(items.map((item) => item.textContent)).toEqual([
      expect.stringContaining('Les Misérables'),
      expect.stringContaining('Notre-Dame de Paris'),
    ])
    expect(within(items[0]!).getByText('In your list')).toBeInTheDocument()
    expect(items[1]).toHaveTextContent('1831 · Victor Hugo')
    expect(router.state.location.search).toBe('?type=book&q=Hugo&author=Victor')

    await user.click(items[1]!)
    expect(await screen.findByRole('heading', { name: 'New entry: Notre-Dame de Paris' }))
    expect(workBody).toEqual({ type: 'book', provider: 'openlibrary', external_id: 'OL1W' })
    expect(screen.getByLabelText('Visibility')).toHaveValue('followers') // my profile's default
    await user.selectOptions(screen.getByLabelText('Status'), 'finished')
    await user.click(screen.getByRole('button', { name: 'Add to my list' }))
    await vi.waitFor(() => expect(router.state.location.pathname).toBe(`/entries/${entryId}`))
    expect(entryId).toMatch(/^[0-9a-f-]{36}$/)
    expect(entryBody).toMatchObject({
      work_id: 'w-notre',
      status: 'finished',
      visibility: 'followers',
      book_format: null,
    })
    expect(await screen.findByRole('heading', { name: 'Notre-Dame de Paris' })).toBeInTheDocument()
  })

  it('keeps the title typed when the type changes, and searches it again', async () => {
    serve()
    const queries = serveLookup(() => HttpResponse.json(lookupResult()))
    const user = userEvent.setup()
    renderApp('/add')
    await user.type(await screen.findByLabelText('Title'), 'Vertigo')
    await user.click(screen.getByRole('button', { name: 'Film' }))
    expect(screen.getByLabelText('Title')).toHaveValue('Vertigo')
    await vi.waitFor(() => expect(queries).toHaveLength(1), { timeout: 3000 })
    expect(Object.fromEntries(queries[0]!)).toEqual({ type: 'film', q: 'Vertigo' })
  })

  it('checks an ISBN before searching, and offers the manual form with it when not found', async () => {
    serve()
    const queries = serveLookup(() => HttpResponse.json(lookupResult()))
    const user = userEvent.setup()
    const { router } = renderApp('/add')
    const isbn = await screen.findByLabelText('ISBN')
    await user.type(isbn, '2070360246')
    await user.click(screen.getByRole('button', { name: 'Search by ISBN' }))
    expect(screen.getByText('This is not a valid ISBN.')).toBeInTheDocument()
    expect(queries).toHaveLength(0)

    await user.clear(isbn)
    await user.type(isbn, '2-07-036024-5')
    await user.click(screen.getByRole('button', { name: 'Search by ISBN' }))
    expect(await screen.findByText('Nothing found.')).toBeInTheDocument()
    expect(Object.fromEntries(queries[0]!)).toEqual({ type: 'book', isbn: '9782070360246' })

    await user.click(screen.getByRole('link', { name: 'Not found? Enter it manually' }))
    expect(router.state.location.search).toBe('?type=book&isbn=9782070360246')
    expect(await screen.findByRole('heading', { name: 'New book' })).toBeInTheDocument()
    expect(screen.getByLabelText('ISBN')).toHaveValue('9782070360246')
  })

  it('keeps the ISBN searched on the book created from a result', async () => {
    serve()
    serveLookup(() => HttpResponse.json(lookupResult({ external: [candidate()] })))
    let workBody: unknown = null
    server.use(
      http.post(`${API}/works/`, async ({ request }) => {
        workBody = await request.json()
        return HttpResponse.json(makeWork({ id: 'w-new' }), { status: 201 })
      }),
    )
    const user = userEvent.setup()
    renderApp('/add?type=book&isbn=9782070360246')
    await user.click(await screen.findByRole('button', { name: /Notre-Dame de Paris/ }))
    await screen.findByRole('heading', { name: /^New entry/ })
    expect(workBody).toEqual({
      type: 'book',
      provider: 'openlibrary',
      external_id: 'OL1W',
      isbn: '9782070360246',
    })
  })

  it('finds a video by its link only, and says when the platform is not supported', async () => {
    serve()
    serveLookup(() =>
      HttpResponse.json(
        {
          detail: 'Only YouTube, Vimeo and Dailymotion videos are supported.',
          code: 'unsupported_platform',
        },
        { status: 400 },
      ),
    )
    const user = userEvent.setup()
    renderApp('/add')
    await user.click(await screen.findByRole('button', { name: 'Video' }))
    expect(screen.queryByLabelText('Title')).toBeNull()
    expect(screen.queryByRole('link', { name: /Enter it manually/ })).toBeNull()
    await user.type(screen.getByLabelText('Link of the video'), 'https://example.com/v/1')
    await user.click(screen.getByRole('button', { name: 'Find the video' }))
    expect(
      await screen.findByText('Only YouTube, Vimeo and Dailymotion videos are supported.'),
    ).toBeInTheDocument()
  })

  it('opens my entry when the video is already in my list', async () => {
    const video = makeWork({ id: 'w-video', type: 'video', title: 'A talk' })
    serve([makeEntry({ id: 'e-video' }, video)])
    const queries = serveLookup(() => HttpResponse.json(lookupResult({ local: [video] })))
    const user = userEvent.setup()
    const { router } = renderApp('/add?type=video')
    await user.type(await screen.findByLabelText('Link of the video'), 'https://youtu.be/abc')
    await user.click(screen.getByRole('button', { name: 'Find the video' }))
    await user.click(await screen.findByRole('button', { name: /A talk/ }))
    await vi.waitFor(() => expect(router.state.location.pathname).toBe('/entries/e-video'))
    expect(Object.fromEntries(queries[0]!)).toEqual({ type: 'video', url: 'https://youtu.be/abc' })
  })

  it('explains the rate limit of the search in plain words', async () => {
    serve()
    serveLookup(() =>
      HttpResponse.json({ detail: 'Request was throttled.', code: 'throttled' }, { status: 429 }),
    )
    renderApp('/add?type=film&q=Vertigo')
    expect(
      await screen.findByText('Too many searches in a short time. Wait a minute and try again.'),
    ).toBeInTheDocument()
  })

  it('creates a work typed by hand, with the errors of the server under their field', async () => {
    serve()
    const bodies: unknown[] = []
    server.use(
      http.post(`${API}/works/`, async ({ request }) => {
        bodies.push(await request.json())
        if (bodies.length === 1) {
          return HttpResponse.json(
            {
              detail: 'Invalid input.',
              code: 'invalid',
              errors: { details: { runtime_minutes: ['Ensure this value is at most 3000.'] } },
            },
            { status: 400 },
          )
        }
        return HttpResponse.json(makeWork({ id: 'w-m', type: 'film', title: 'M' }), {
          status: 201,
        })
      }),
    )
    const user = userEvent.setup()
    renderApp('/add/manual?type=film&title=M')
    expect(await screen.findByRole('heading', { name: 'New film' })).toBeInTheDocument()
    expect(screen.queryByLabelText('ISBN')).toBeNull() // a book field
    await user.type(screen.getByLabelText('Directors'), 'Fritz Lang')
    await user.type(screen.getByLabelText('Year'), '1931')
    await user.type(screen.getByLabelText('Runtime (minutes)'), '99999')
    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByText('Ensure this value is at most 3000.')).toBeInTheDocument()
    expect(bodies[0]).toEqual({
      type: 'film',
      title: 'M',
      year: 1931,
      details: { directors: ['Fritz Lang'], runtime_minutes: 99999 },
    })

    const runtime = screen.getByLabelText('Runtime (minutes)')
    await user.clear(runtime)
    await user.type(runtime, '117')
    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByRole('heading', { name: 'New entry: M' })).toBeInTheDocument()
  })

  it('refuses a manual work without title', async () => {
    serve()
    const user = userEvent.setup()
    renderApp('/add/manual?type=book')
    await user.click(await screen.findByRole('button', { name: 'Next' }))
    expect(screen.getByText('Required.')).toBeInTheDocument()
  })
})

describe('Complete a book (OEU-10)', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  it('fills only the empty fields, then shows them on the entry', async () => {
    const book = makeWork({ id: 'w-b', details: { publisher: 'Gallimard', kind: null } })
    serve([makeEntry({ id: 'e-b' }, book)])
    let body: unknown = null
    server.use(
      http.patch(`${API}/works/w-b/`, async ({ request }) => {
        body = await request.json()
        return HttpResponse.json({
          ...book,
          details: { publisher: 'Gallimard', collection: 'Folio', kind: 'novel' },
        })
      }),
    )
    const user = userEvent.setup()
    const { router } = renderApp('/entries/e-b')
    await user.click(
      await screen.findByRole('link', { name: 'Complete the publisher, collection or form' }),
    )
    expect(await screen.findByRole('heading', { name: 'Complete: Les Misérables' }))
    expect(screen.getByText('Gallimard')).toBeInTheDocument()
    expect(screen.queryByLabelText('Publisher')).toBeNull() // already set: not editable
    await user.type(screen.getByLabelText('Collection'), 'Folio')
    await user.selectOptions(screen.getByLabelText('Form'), 'novel')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    await vi.waitFor(() => expect(router.state.location.pathname).toBe('/entries/e-b'))
    expect(body).toEqual({ details: { collection: 'Folio', kind: 'novel' } })
    expect(await screen.findByText('Novel · Gallimard · Folio')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: /Complete the publisher/ })).toBeNull()
  })
})
