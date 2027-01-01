import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../../auth/session'
import i18n from '../../i18n'
import { makeWork } from '../../test/fixtures'
import { fakeJwt } from '../../test/jwt'
import { renderApp } from '../../test/render'
import { API, server } from '../../test/server'
import type { Candidate, LookupResult } from '../../works/api'

const place = {
  street_address: '1 place du Théâtre',
  postal_code: '44000',
  city: 'Nantes',
  insee: '44109',
  country: 'FR',
  latitude: 47.21,
  longitude: -1.56,
}

const misanthrope: Candidate = {
  type: 'show',
  provider: 'datatourisme',
  external_id: 'dt-1',
  title: 'Le Misanthrope',
  original_title: null,
  year: null,
  people: [],
  details: { kind: 'theatre', datatourisme_uuid: 'dt-1' },
  artwork_url: null,
  work_id: null,
  synopsis: 'Alceste hates flattery.',
  performances: [
    {
      starts_on: '2099-02-01',
      starts_at: '20:30:00',
      ends_at: null,
      timezone: 'Europe/Paris',
      place,
      venue_id: null,
    },
    {
      starts_on: '2099-02-02',
      starts_at: '20:30:00',
      ends_at: null,
      timezone: 'Europe/Paris',
      place,
      venue_id: null,
    },
  ],
  contact_name: 'Théâtre Graslin',
  attribution: { source: 'DATAtourisme', license: 'Licence Ouverte', producer: 'Nantes Tourisme' },
}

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

/** The session and the show routes; returns what the app sent. */
function serve(lookup: Partial<LookupResult> = {}) {
  const sent = {
    lookups: [] as URLSearchParams[],
    venues: [] as Record<string, unknown>[],
    works: [] as Record<string, unknown>[],
    suggests: [] as URLSearchParams[],
  }
  server.use(
    http.post(`${API}/auth/token/refresh/`, () =>
      HttpResponse.json({ access: fakeJwt(900), refresh: 'r2' }),
    ),
    http.get(`${API}/entries/`, () => HttpResponse.json({ results: [], cursor: 'T1', next: null })),
    http.get(`${API}/me/`, () => HttpResponse.json({ default_visibility: 'friends' })),
    http.get(`${API}/works/lookup/`, ({ request }) => {
      sent.lookups.push(new URL(request.url).searchParams)
      return HttpResponse.json({
        local: [],
        external: [],
        provider: 'datatourisme',
        providers_failed: false,
        ...lookup,
      })
    }),
    http.get(`${API}/names/suggest/`, ({ request }) => {
      const query = new URL(request.url).searchParams
      sent.suggests.push(query)
      return HttpResponse.json(
        query.get('role') === 'director' ? [{ name: 'Clément Hervieu-Léger', uses: 3 }] : [],
      )
    }),
    http.get(`${API}/venues/`, () => HttpResponse.json([graslin])),
    http.get(`${API}/venues/nearby/`, () => new HttpResponse(null, { status: 204 })),
    http.post(`${API}/venues/`, async ({ request }) => {
      const body = (await request.json()) as Record<string, unknown>
      sent.venues.push(body)
      return HttpResponse.json({ ...graslin, ...body }, { status: 201 })
    }),
    http.post(`${API}/works/`, async ({ request }) => {
      const body = (await request.json()) as Record<string, unknown>
      sent.works.push(body)
      return HttpResponse.json(
        makeWork({ id: 'w-show', type: 'show', title: body.title as string }),
        { status: 201 },
      )
    }),
  )
  return sent
}

describe('Add a show (#107)', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  it('says to wait when the searches of shows are limited (10 a minute)', async () => {
    serve()
    server.use(
      http.get(`${API}/works/lookup/`, () =>
        HttpResponse.json({ detail: 'Request was throttled.', code: 'throttled' }, { status: 429 }),
      ),
    )
    const user = userEvent.setup()
    renderApp('/add?type=show')

    const search = await screen.findByRole('search')
    await user.type(within(search).getByLabelText('Title *'), 'Misan')
    await user.type(within(search).getByLabelText('Town *'), 'Nantes')
    await user.click(within(search).getByRole('button', { name: 'Search' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Too many searches')
  })

  it('searches by title and town, then completes a DATAtourisme result', async () => {
    const sent = serve({ external: [misanthrope] })
    const user = userEvent.setup()
    renderApp('/add?type=show')

    const search = await screen.findByRole('search')
    const button = within(search).getByRole('button', { name: 'Search' })
    await user.type(within(search).getByLabelText('Title *'), 'Misan')
    // Both are required.
    expect(button).toBeDisabled()
    await user.type(within(search).getByLabelText('Town *'), 'Nantes')
    await user.click(button)
    await waitFor(() => expect(sent.lookups).toHaveLength(1))
    expect(Object.fromEntries(sent.lookups[0]!)).toEqual({
      type: 'show',
      q: 'Misan',
      city: 'Nantes',
    })
    const result = await screen.findByRole('button', { name: /Le Misanthrope/ })
    expect(result).toHaveTextContent('Theatre · 1 place du Théâtre · Nantes')

    await user.click(result)
    expect(await screen.findByRole('heading', { name: 'New show' })).toBeInTheDocument()
    expect(screen.getByText(/Data: DATAtourisme · Nantes Tourisme · Licence Ouverte/))
    expect(screen.getByLabelText('Title *')).toHaveValue('Le Misanthrope')
    expect(screen.getByLabelText('Kind')).toHaveValue('theatre')
    // The next date is kept, the other one is to check.
    expect(screen.getByRole('group', { name: 'Performance 1' })).toBeInTheDocument()
    expect(screen.queryByRole('group', { name: 'Performance 2' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('checkbox', { name: /Feb 2, 2099/ }))
    expect(screen.getByRole('group', { name: 'Performance 2' })).toBeInTheDocument()

    // A director picked among the names already typed (OEU-16).
    const directors = screen.getByRole('group', { name: 'Directors' })
    await user.type(within(directors).getByLabelText('Directors'), 'Clé')
    await user.click(
      await within(directors).findByRole('button', { name: 'Clément Hervieu-Léger' }),
    )
    expect(within(directors).getByRole('button', { name: 'Remove Clément Hervieu-Léger' }))
    expect(sent.suggests.at(-1)?.get('role')).toBe('director')

    // The address has no name: the record's contact names it, in both performances.
    await user.click(screen.getAllByRole('button', { name: 'Use “Théâtre Graslin”' })[0]!)
    expect(
      screen.getAllByLabelText('Venue name *').map((field) => (field as HTMLInputElement).value),
    ).toEqual(['Théâtre Graslin', 'Théâtre Graslin'])

    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByRole('heading', { name: /Le Misanthrope/ })).toBeInTheDocument()
    expect(sent.venues).toHaveLength(1)
    expect(sent.venues[0]).toMatchObject({
      name: 'Théâtre Graslin',
      city: 'Nantes',
      insee: '44109',
      latitude: 47.21,
    })
    const work = sent.works[0]!
    expect(work).toMatchObject({
      type: 'show',
      title: 'Le Misanthrope',
      synopsis: 'Alceste hates flattery.',
      datatourisme_uuid: 'dt-1',
      details: { kind: 'theatre', directors: ['Clément Hervieu-Léger'] },
    })
    expect(work.performances).toEqual([
      expect.objectContaining({
        venue_id: sent.venues[0]!.id,
        starts_on: '2099-02-01',
        starts_at: '20:30:00',
        timezone: 'Europe/Paris',
      }),
      expect.objectContaining({ venue_id: sent.venues[0]!.id, starts_on: '2099-02-02' }),
    ])
  })

  it('says when DATAtourisme does not answer, and offers the form by hand', async () => {
    serve({ providers_failed: true })
    const user = userEvent.setup()
    renderApp('/add?type=show&q=Misan&city=Nantes')

    expect(await screen.findByText(/DATAtourisme is not answering/)).toBeInTheDocument()
    expect(screen.getByText('No show found with this title in this town.'))
    await user.click(screen.getByRole('link', { name: 'Not found? Enter it manually' }))
    expect(await screen.findByRole('heading', { name: 'New show' })).toBeInTheDocument()
    expect(screen.getByLabelText('Title *')).toHaveValue('Misan')
  })

  it('types a show by hand at a known venue, with a date and times', async () => {
    const sent = serve()
    const user = userEvent.setup()
    renderApp('/add/show?title=Cyrano')

    await user.click(await screen.findByRole('button', { name: 'Next' }))
    expect(screen.getByText('Choose a venue or create one.')).toBeInTheDocument()
    expect(sent.works).toEqual([])

    const performance = screen.getByRole('group', { name: 'Performance 1' })
    await user.type(within(performance).getByLabelText('Venue *'), 'Gras')
    await user.click(
      await within(performance).findByRole('button', { name: 'Théâtre Graslin, Nantes' }),
    )
    expect(within(performance).getByText('Théâtre Graslin, Nantes')).toBeInTheDocument()
    await user.type(within(performance).getByLabelText('Start'), '20:30')
    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(within(performance).getByText('A time needs a date.')).toBeInTheDocument()

    await user.type(within(performance).getByLabelText('Date'), '2099-05-04')
    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByRole('heading', { name: /Cyrano/ })).toBeInTheDocument()
    // A known venue is not created again.
    expect(sent.venues).toEqual([])
    expect(sent.works[0]).toMatchObject({
      title: 'Cyrano',
      details: {},
      performances: [
        expect.objectContaining({
          venue_id: 'v-graslin',
          starts_on: '2099-05-04',
          starts_at: '20:30:00',
        }),
      ],
    })
  })

  it('tries again after a failed save: the same show, a renamed venue created anew', async () => {
    const sent = serve()
    const failed: Record<string, unknown>[] = []
    server.use(
      http.post(
        `${API}/works/`,
        async ({ request }) => {
          failed.push((await request.json()) as Record<string, unknown>)
          return HttpResponse.json({ code: 'server' }, { status: 503 })
        },
        { once: true },
      ),
    )
    const user = userEvent.setup()
    renderApp('/add/show?title=Cyrano')

    const performance = await screen.findByRole('group', { name: 'Performance 1' })
    await user.type(within(performance).getByLabelText('Venue *'), 'Graslin')
    await user.click(within(performance).getByRole('button', { name: 'New venue: “Graslin”' }))
    await user.click(screen.getByRole('button', { name: 'Next' }))
    await waitFor(() => expect(failed).toHaveLength(1))
    expect(await screen.findByRole('alert')).toBeInTheDocument()

    const name = within(performance).getByLabelText('Venue name *')
    await user.clear(name)
    await user.type(name, 'Théâtre Graslin')
    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByRole('heading', { name: /Cyrano/ })).toBeInTheDocument()

    // The venue created by the failed save kept its name: the renamed one is a new venue.
    expect(sent.venues.map((v) => v.name)).toEqual(['Graslin', 'Théâtre Graslin'])
    expect(sent.venues[0]!.id).not.toBe(sent.venues[1]!.id)
    const work = sent.works[0]!
    expect(work.id).toBe(failed[0]!.id)
    expect(work.performances).toEqual([expect.objectContaining({ venue_id: sent.venues[1]!.id })])
  })
})
