import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../../auth/session'
import type { Entry, EntryWrite, Work } from '../../entries/types'
import i18n from '../../i18n'
import type { Performance } from '../../shows/display'
import { orderedPerformances, proposedEndDate } from '../../shows/display'
import type { WorkDetail } from '../../social/api'
import { makeEntry, makeWork } from '../../test/fixtures'
import { fakeJwt } from '../../test/jwt'
import { renderApp } from '../../test/render'
import { API, server } from '../../test/server'

/* Issue #107, step 2: a show's page, its performances, what a reader adds (OEU-18). */

const graslin = {
  id: 'v-graslin',
  name: 'Théâtre Graslin',
  street_address: null,
  postal_code: null,
  city: 'Nantes',
  insee: '44109',
  country: 'FR',
  latitude: null,
  longitude: null,
  website: null,
  datatourisme_uuid: null,
}

function performance(patch: Partial<Performance>): Performance {
  return {
    id: crypto.randomUUID(),
    venue: graslin,
    hall: null,
    starts_on: null,
    starts_at: null,
    ends_at: null,
    timezone: 'Europe/Paris',
    canceled: false,
    ...patch,
  }
}

const past = performance({ id: 'p-past', starts_on: '2026-11-02', starts_at: '20:30:00' })
const next = performance({ id: 'p-next', starts_on: '2099-02-01', starts_at: '20:30:00' })
const canceled = performance({ id: 'p-off', starts_on: '2099-03-01', canceled: true })

function show(patch: Partial<Work> = {}): Work {
  return makeWork({
    id: 'w-show',
    type: 'show',
    title: 'Le Misanthrope',
    people: ['Molière'],
    year: null,
    details: {
      kind: 'theatre',
      playwrights: ['Molière'],
      directors: [],
      cast_members: [],
      company: null,
      duration_minutes: 150,
      url: null,
    },
    performances: [past, canceled, next],
    attribution: {
      source: 'DATAtourisme',
      license: 'Licence Ouverte',
      producer: 'Nantes Tourisme',
    },
    ...patch,
  })
}

function detail(work: Work): WorkDetail {
  return {
    ...work,
    stats: { entry_count: 1, rating_objective_avg: null, rating_personal_avg: null },
  } as WorkDetail
}

/** The session, my entries and the show's routes; returns what the app sent. */
function serve(entries: Entry[], initial: Work = show()) {
  let work = initial
  const sent = {
    venues: [] as Record<string, unknown>[],
    performances: [] as Record<string, unknown>[],
    patches: [] as Record<string, unknown>[],
    puts: [] as EntryWrite[],
  }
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
      HttpResponse.json({ pseudo: 'moi', default_visibility: 'private' }),
    ),
    http.get(`${API}/works/:id/`, () => HttpResponse.json(detail(work))),
    http.get(`${API}/works/:id/entries/`, () => HttpResponse.json({ results: [], next: null })),
    http.get(`${API}/venues/`, () => HttpResponse.json([graslin])),
    http.get(`${API}/names/suggest/`, () => HttpResponse.json([])),
    http.post(`${API}/venues/`, async ({ request }) => {
      const body = (await request.json()) as Record<string, unknown>
      sent.venues.push(body)
      return HttpResponse.json({ ...graslin, ...body }, { status: 201 })
    }),
    http.post(`${API}/works/:id/performances/`, async ({ request }) => {
      const body = (await request.json()) as Record<string, unknown>
      sent.performances.push(body)
      const same = work.performances.find(
        (p) => p.venue.id === body.venue_id && p.starts_on === (body.starts_on ?? null),
      )
      if (same) return HttpResponse.json({ ...same, code: 'already_exists' })
      const venue = sent.venues.find((v) => v.id === body.venue_id) ?? graslin
      const added = performance({
        ...(body as Partial<Performance>),
        venue: { ...graslin, ...venue } as Performance['venue'],
      })
      work = { ...work, performances: [...work.performances, added] }
      return HttpResponse.json(added, { status: 201 })
    }),
    http.patch(`${API}/works/:id/`, async ({ request }) => {
      const body = (await request.json()) as { details: Record<string, unknown> }
      sent.patches.push(body)
      work = { ...work, details: { ...work.details, ...body.details } }
      return HttpResponse.json(work)
    }),
    http.put(`${API}/entries/:id/`, async ({ request, params }) => {
      const body = (await request.json()) as EntryWrite
      sent.puts.push(body)
      const entry = entries.find((item) => item.id === params.id)!
      return HttpResponse.json({ ...entry, ...body, work, updated_at: '2026-12-02T10:00:00Z' })
    }),
  )
  return sent
}

const listed = (list: HTMLElement) =>
  within(list)
    .getAllByRole('listitem')
    .map((item) => item.textContent)

describe('Shows (#107, step 2)', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  it("shows a show's page: credits, performances to come first, the credit of the data", async () => {
    serve([])
    renderApp('/works/w-show')

    const block = within(await screen.findByRole('region', { name: 'Show' }))
    expect(block.getByText('Theatre · 150 min')).toBeInTheDocument()
    expect(block.getByText('Written by Molière')).toBeInTheDocument()
    expect(listed(block.getByRole('list'))).toEqual([
      expect.stringMatching(/^Théâtre Graslin, Nantes · .*2099 20:30$/),
      expect.stringMatching(/2099 · canceled$/),
      expect.stringMatching(/2026 20:30$/),
    ])
    expect(screen.getByText(/Source: DATAtourisme \(Nantes Tourisme\)/)).toBeInTheDocument()
    expect(block.getByRole('link', { name: 'Add a performance' })).toBeInTheDocument()
    // Not in my list: no pencil, a report instead.
    expect(block.queryByRole('link', { name: 'Complete the show' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Report wrong information/ })).toBeInTheDocument()
  })

  it('adds a performance at a new venue, then comes back to the page', async () => {
    const sent = serve([])
    const user = userEvent.setup()
    renderApp('/works/w-show')

    await user.click(await screen.findByRole('link', { name: 'Add a performance' }))
    expect(
      await screen.findByRole('heading', { name: 'Add a performance of “Le Misanthrope”' }),
    ).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Add' }))
    expect(screen.getByText('Choose a venue or create one.')).toBeInTheDocument()
    expect(sent.performances).toEqual([])

    await user.type(screen.getByRole('textbox', { name: 'Venue *' }), 'Le lieu unique')
    await user.click(screen.getByRole('button', { name: 'New venue: “Le lieu unique”' }))
    await user.type(screen.getByRole('textbox', { name: 'Town' }), 'Nantes')
    await user.type(screen.getByLabelText('Date'), '2099-04-10')
    await user.click(screen.getByRole('button', { name: 'Add' }))

    await screen.findByRole('region', { name: 'Show' })
    expect(sent.venues).toEqual([
      expect.objectContaining({ name: 'Le lieu unique', city: 'Nantes' }),
    ])
    expect(sent.performances).toEqual([
      expect.objectContaining({ venue_id: sent.venues[0]!.id, starts_on: '2099-04-10' }),
    ])
    const block = within(screen.getByRole('region', { name: 'Show' }))
    await waitFor(() => expect(listed(block.getByRole('list'))).toHaveLength(4))
  })

  it('says so when the performance was already known', async () => {
    const sent = serve([])
    const user = userEvent.setup()
    renderApp('/works/w-show/performances/new')

    await user.type(await screen.findByRole('textbox', { name: 'Venue *' }), 'Gras')
    await user.click(await screen.findByRole('button', { name: 'Théâtre Graslin, Nantes' }))
    await user.type(screen.getByLabelText('Date'), '2099-02-01')
    await user.click(screen.getByRole('button', { name: 'Add' }))
    expect(await screen.findByText(/already known: nothing was added/)).toBeInTheDocument()
    expect(sent.venues).toEqual([])
    expect(screen.getByRole('button', { name: 'Add' })).toBeDisabled()
  })

  it('completes only the empty fields of a show of my list', async () => {
    const entry = makeEntry({ id: 'e1', status: 'planned' }, show())
    const sent = serve([entry])
    const user = userEvent.setup()
    renderApp('/entries/e1')

    await user.click(await screen.findByRole('link', { name: 'Complete the show' }))
    await screen.findByRole('heading', { name: 'Complete “Le Misanthrope”' })
    // Filled fields are shown, not edited.
    expect(screen.getByText('Molière')).toBeInTheDocument()
    expect(screen.queryByRole('group', { name: 'Playwrights' })).not.toBeInTheDocument()
    await user.type(screen.getByRole('textbox', { name: 'Directors' }), 'Clément Hervieu-Léger')
    await user.click(screen.getByRole('button', { name: 'Add “Clément Hervieu-Léger”' }))
    await user.type(screen.getByRole('textbox', { name: "URL of the show's page" }), 'nope')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    expect(screen.getByText(/starting with http/)).toBeInTheDocument()
    expect(sent.patches).toEqual([])

    await user.clear(screen.getByRole('textbox', { name: "URL of the show's page" }))
    await user.type(
      screen.getByRole('textbox', { name: "URL of the show's page" }),
      'https://example.org/misanthrope',
    )
    await user.click(screen.getByRole('button', { name: 'Save' }))
    expect(await screen.findByText('Directed by Clément Hervieu-Léger')).toBeInTheDocument()
    expect(sent.patches).toEqual([
      {
        details: {
          directors: ['Clément Hervieu-Léger'],
          url: 'https://example.org/misanthrope',
        },
      },
    ])
    expect(screen.getByRole('link', { name: "The show's page" })).toHaveAttribute(
      'href',
      'https://example.org/misanthrope',
    )
  })

  it('chooses the performance I saw, its date proposed as the end date', async () => {
    const entry = makeEntry({ id: 'e1', status: 'planned' }, show())
    const sent = serve([entry])
    const user = userEvent.setup()
    renderApp('/entries/e1/edit')

    const choice = await screen.findByRole('combobox', { name: 'Performance' })
    await user.selectOptions(choice, 'p-past')
    await user.click(screen.getByRole('button', { name: /^Seen on .*2026: make it the end date$/ }))
    expect(screen.getByRole('combobox', { name: 'Status' })).toHaveValue('finished')
    await user.click(screen.getByRole('button', { name: 'Save' }))

    await waitFor(() => expect(sent.puts).toHaveLength(1))
    expect(sent.puts[0]).toMatchObject({
      performance_id: 'p-past',
      status: 'finished',
      finished_on: '2026-11-02',
    })
    // The detail marks it.
    expect(await screen.findByText(/2026 20:30 \(seen\)$/)).toBeInTheDocument()
  })

  it('orders the performances and proposes only a date already past', () => {
    expect(orderedPerformances([past, canceled, next], '2027-01-01').map((p) => p.id)).toEqual([
      'p-next',
      'p-off',
      'p-past',
    ])
    expect(proposedEndDate(past, '2027-01-01')).toBe('2026-11-02')
    expect(proposedEndDate(next, '2027-01-01')).toBeNull()
    expect(proposedEndDate(undefined)).toBeNull()
  })
})
