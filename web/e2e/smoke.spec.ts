import { expect, test, type Page } from '@playwright/test'

/** An unsigned JWT that expires in 15 minutes (the web app only reads `exp`). */
function jwt(): string {
  const encode = (value: object) => Buffer.from(JSON.stringify(value)).toString('base64url')
  return `${encode({ alg: 'none' })}.${encode({ exp: Math.floor(Date.now() / 1000) + 900 })}.sig`
}

const entry = {
  id: '0193f6d2-7a4c-7000-8000-000000000001',
  work: {
    id: 'w1',
    type: 'book',
    title: 'Les Misérables',
    original_title: null,
    year: 1862,
    original_language: 'fr',
    genres: [],
    synopsis: '',
    source: 'manual',
    people: ['Victor Hugo'],
    details: { isbn13: '9782070360246', kind: 'novel' },
    performances: [],
    attribution: null,
    artwork: { status: 'none', url: null, thumbnail_url: null },
    created_at: '2026-01-01T10:00:00Z',
    updated_at: '2026-01-01T10:00:00Z',
  },
  work_type: 'book',
  finished_on: '2026-11-02',
  status: 'finished',
  rating_objective: 4,
  rating_personal: null,
  review: '',
  shared_note: '',
  quote: '',
  visibility: 'private',
  book_format: null,
  medium: null,
  language_version: null,
  seasons_watched: null,
  performance_id: null,
  top_rank: null,
  tags: [],
  loans: [],
  created_at: '2026-11-02T10:00:00Z',
  updated_at: '2026-11-02T10:00:00Z',
  deleted: false,
  deleted_at: null,
}

/** Mocked API: never the real server. */
async function mockApi(page: Page) {
  const seen = { types: [] as (string | undefined)[], logout: 0, put: null as unknown }
  // The sync: `entries/`, with or without `?since=` / `&after=`. As the server: with `since`,
  // only what changed after the cursor (nothing here), never the entry as it was before a save.
  await page.route(
    (url) => url.pathname === '/api/v1/entries/',
    (route) => {
      seen.types.push(route.request().headers()['x-vulubu-types'])
      const since = new URL(route.request().url()).searchParams.has('since')
      return route.request().headers()['authorization']
        ? route.fulfill({
            json: { results: since ? [] : [entry], cursor: '2026-11-02T10:00:00Z', next: null },
          })
        : route.fulfill({ status: 401, json: { detail: 'no', code: 'not_authenticated' } })
    },
  )
  await page.route(`**/api/v1/entries/${entry.id}/`, async (route) => {
    seen.put = route.request().postDataJSON()
    return route.fulfill({
      json: { ...entry, ...(seen.put as object), updated_at: '2026-12-29T10:00:00Z' },
    })
  })
  await page.route('**/api/v1/auth/token/', (route) =>
    route.fulfill({ json: { access: jwt(), refresh: 'r1' } }),
  )
  await page.route('**/api/v1/auth/token/refresh/', (route) =>
    route.fulfill({ json: { access: jwt(), refresh: 'r2' } }),
  )
  await page.route('**/api/v1/auth/logout/', (route) => {
    seen.logout++
    return route.fulfill({ status: 204 })
  })
  return seen
}

test('log in, see my entries, edit one, stay logged in after a reload, log out', async ({
  page,
}) => {
  const seen = await mockApi(page)
  await page.goto('/')
  await expect(page).toHaveURL(/\/login$/)

  await page.getByLabel('E-mail address').fill('ana@example.org')
  await page.getByLabel('Password').fill('secret')
  await page.getByRole('button', { name: 'Log in' }).click()
  await expect(page.getByRole('heading', { name: 'My entries' })).toBeVisible()
  await expect(page.getByRole('link', { name: /Les Misérables/ })).toBeVisible()
  expect(seen.types[0]).toBe('book,film,series,video,show')

  await page.getByRole('link', { name: /Les Misérables/ }).click()
  await expect(page.getByRole('heading', { name: 'Les Misérables' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Place des Libraires' })).toBeVisible()
  await page.getByRole('link', { name: 'Edit' }).click()
  await page.getByRole('button', { name: '2 out of 5 hearts' }).click()
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(page.getByRole('img', { name: 'Personal rating: 2 out of 5' })).toBeVisible()
  expect(seen.put).toMatchObject({ rating_objective: 4, rating_personal: 2, status: 'finished' })

  await page.reload()
  await expect(page.getByRole('heading', { name: 'Les Misérables' })).toBeVisible()

  // Log out is at the bottom of the profile, as on Android (#105).
  await page.route('**/api/v1/me/', (route) =>
    route.fulfill({
      json: {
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
      },
    }),
  )
  await page.getByRole('link', { name: 'Profile' }).click()
  await page.getByRole('button', { name: 'Log out' }).click()
  await expect(page.getByRole('heading', { name: 'Log in' })).toBeVisible()
  expect(seen.logout).toBe(1)
})

test('add a film: search, pick a result, create the entry', async ({ page }) => {
  await mockApi(page)
  const film = {
    ...entry.work,
    id: 'w2',
    type: 'film',
    title: 'Vertigo',
    year: 1958,
    people: ['Alfred Hitchcock'],
    details: { directors: ['Alfred Hitchcock'] },
  }
  const sent = { lookup: '', work: null as unknown, entry: null as unknown }
  await page.route('**/api/v1/works/lookup/**', (route) => {
    sent.lookup = new URL(route.request().url()).search
    return route.fulfill({
      json: {
        local: [],
        external: [
          {
            type: 'film',
            provider: 'tmdb',
            external_id: '426',
            title: 'Vertigo',
            original_title: null,
            year: 1958,
            people: ['Alfred Hitchcock'],
            details: {},
            artwork_url: null,
            work_id: null,
            synopsis: '',
            performances: [],
            contact_name: null,
            attribution: null,
          },
        ],
        provider: 'TMDB',
        providers_failed: false,
      },
    })
  })
  await page.route('**/api/v1/works/', (route) => {
    sent.work = route.request().postDataJSON()
    return route.fulfill({ status: 201, json: film })
  })
  await page.route('**/api/v1/me/', (route) =>
    route.fulfill({ json: { default_visibility: 'private' } }),
  )
  await page.route(
    (url) =>
      /^\/api\/v1\/entries\/[0-9a-f-]{36}\/$/.test(url.pathname) &&
      !url.pathname.includes(entry.id),
    (route) => {
      sent.entry = route.request().postDataJSON()
      const id = new URL(route.request().url()).pathname.split('/').at(-2)
      return route.fulfill({
        json: { ...entry, ...(sent.entry as object), id, work: film, work_type: 'film' },
      })
    },
  )

  await page.goto('/login')
  await page.getByLabel('E-mail address').fill('ana@example.org')
  await page.getByLabel('Password').fill('secret')
  await page.getByRole('button', { name: 'Log in' }).click()
  await page.getByRole('link', { name: 'Add', exact: true }).click()
  await page.getByRole('button', { name: 'Film' }).click()
  await page.getByLabel('Title').fill('Vertigo')
  await page.getByRole('button', { name: 'Search', exact: true }).click()
  await page.getByRole('button', { name: /Vertigo/ }).click()
  await expect(page.getByRole('heading', { name: 'New entry: Vertigo' })).toBeVisible()
  expect(sent.lookup).toBe('?type=film&q=Vertigo')
  expect(sent.work).toEqual({ type: 'film', provider: 'tmdb', external_id: '426' })
  await page.getByRole('button', { name: 'Add to my list' }).click()
  await expect(page.getByRole('heading', { name: 'Vertigo' })).toBeVisible()
  expect(sent.entry).toMatchObject({ work_id: 'w2', status: 'planned', medium: null })
})

test('feed: open a work, see the community, add it to my list in one gesture', async ({ page }) => {
  await mockApi(page)
  const work = {
    ...entry.work,
    id: 'w3',
    title: 'Germinal',
    people: ['Émile Zola'],
    details: { publisher: 'Gallimard' },
    source: 'bnf',
    attribution: { source: 'BnF', license: 'Licence Ouverte Etalab 2.0', producer: null },
  }
  const shared = {
    id: '0193f6d2-7a4c-7000-8000-0000000000aa',
    author: { pseudo: 'marie', avatar_url: null },
    work,
    work_type: 'book',
    finished_on: '2026-12-20',
    status: 'finished',
    rating_objective: 4,
    rating_personal: 5,
    shared_note: 'Un choc.',
    quote: '',
    visibility: 'public',
    book_format: null,
    medium: null,
    language_version: null,
    seasons_watched: null,
    performance_id: null,
    created_at: '2026-12-20T10:00:00Z',
  }
  let put: unknown = null
  await page.route('**/api/v1/me/', (route) =>
    route.fulfill({ json: { default_visibility: 'friends' } }),
  )
  await page.route('**/api/v1/feed/**', (route) =>
    route.fulfill({ json: { results: [shared], next: null } }),
  )
  await page.route('**/api/v1/works/w3/', (route) =>
    route.fulfill({
      json: { ...work, stats: { entry_count: 1, rating_objective_avg: 4, rating_personal_avg: 5 } },
    }),
  )
  await page.route('**/api/v1/works/w3/entries/**', (route) =>
    route.fulfill({ json: { results: [shared], next: null } }),
  )
  await page.route(
    (url) =>
      /^\/api\/v1\/entries\/[0-9a-f-]{36}\/$/.test(url.pathname) &&
      !url.pathname.includes(entry.id),
    (route) => {
      put = route.request().postDataJSON()
      const id = new URL(route.request().url()).pathname.split('/').at(-2)
      return route.fulfill({ json: { ...entry, ...(put as object), id, work } })
    },
  )

  await page.goto('/login')
  await page.getByLabel('E-mail address').fill('ana@example.org')
  await page.getByLabel('Password').fill('secret')
  await page.getByRole('button', { name: 'Log in' }).click()
  await page.getByRole('link', { name: 'Feed', exact: true }).click()
  await expect(page.getByText('Un choc.')).toBeVisible()
  await page.getByRole('link', { name: 'Germinal' }).click()
  await expect(page.getByRole('heading', { name: 'Germinal' })).toBeVisible()
  await expect(page.getByText('1 reader')).toBeVisible()
  await expect(page.getByText('Objective rating: 4.0 / 5')).toBeVisible()
  await expect(page.getByText(/Source: BnF/)).toBeVisible()
  await page.getByRole('button', { name: '+ To read' }).click()
  await expect(page.getByRole('link', { name: 'In your list: To read' })).toBeVisible()
  expect(put).toMatchObject({ work_id: 'w3', status: 'planned', visibility: 'friends' })
})

test('a show: my entry marks the performance I saw, the page lists them all', async ({ page }) => {
  await mockApi(page)
  const venue = {
    id: 'v1',
    name: 'Théâtre Graslin',
    street_address: null,
    postal_code: null,
    city: 'Nantes',
    insee: null,
    country: 'FR',
    latitude: null,
    longitude: null,
    website: null,
    datatourisme_uuid: null,
  }
  const performance = {
    venue,
    hall: null,
    ends_at: null,
    timezone: 'Europe/Paris',
    canceled: false,
  }
  const work = {
    ...entry.work,
    id: 'w-show',
    type: 'show',
    title: 'Le Misanthrope',
    people: ['Molière'],
    year: null,
    details: { kind: 'theatre', playwrights: ['Molière'], duration_minutes: 150 },
    performances: [
      { ...performance, id: 'p1', starts_on: '2026-11-02', starts_at: '20:30:00' },
      { ...performance, id: 'p2', starts_on: '2099-02-01', starts_at: '20:30:00' },
    ],
    attribution: { source: 'DATAtourisme', license: 'Licence Ouverte', producer: null },
  }
  const mine = { ...entry, id: '0193f6d2-7a4c-7000-8000-0000000000b1', work, work_type: 'show' }
  await page.route(
    (url) => url.pathname === '/api/v1/entries/',
    (route) =>
      route.fulfill({
        json: { results: [{ ...mine, performance_id: 'p1' }], cursor: 'T', next: null },
      }),
  )
  await page.route('**/api/v1/me/', (route) =>
    route.fulfill({ json: { default_visibility: 'friends' } }),
  )
  await page.route('**/api/v1/works/w-show/', (route) =>
    route.fulfill({
      json: {
        ...work,
        stats: { entry_count: 1, rating_objective_avg: 4, rating_personal_avg: null },
      },
    }),
  )
  await page.route('**/api/v1/works/w-show/entries/**', (route) =>
    route.fulfill({ json: { results: [], next: null } }),
  )

  await page.goto('/login')
  await page.getByLabel('E-mail address').fill('ana@example.org')
  await page.getByLabel('Password').fill('secret')
  await page.getByRole('button', { name: 'Log in' }).click()
  await page.getByRole('link', { name: /Le Misanthrope/ }).click()
  await expect(page.getByRole('heading', { name: 'Le Misanthrope' })).toBeVisible()
  await expect(page.getByText(/2026 20:30 \(seen\)$/)).toBeVisible()
  await page.getByRole('link', { name: 'Work page' }).click()
  await expect(page.getByText('Written by Molière')).toBeVisible()
  await expect(page.getByRole('listitem').filter({ hasText: '2099' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Add a performance' })).toBeVisible()
  await expect(page.getByText(/Source: DATAtourisme/)).toBeVisible()
})

test('client-side routes work on reload', async ({ page }) => {
  await page.goto('/about')
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  await expect(page.getByText(/^Version .+ \(\w+\)$/)).toBeVisible()
})

test.describe('installed app', () => {
  test.use({ serviceWorkers: 'allow' })

  test('opens without a network, with my saved entries', async ({ page, context, browserName }) => {
    test.skip(
      browserName === 'webkit',
      'Playwright WebKit and service workers: checked on a real iPhone (docs/pwa.md § 9)',
    )
    const manifest = await page.request.get('/manifest.webmanifest')
    expect(await manifest.json()).toMatchObject({ display: 'standalone', start_url: '/' })
    expect((await page.request.get('/apple-touch-icon-180x180.png')).ok()).toBe(true)

    await mockApi(page)
    await page.goto('/login')
    await page.getByLabel('E-mail address').fill('ana@example.org')
    await page.getByLabel('Password').fill('secret')
    await page.getByRole('button', { name: 'Log in' }).click()
    await expect(page.getByRole('link', { name: /Les Misérables/ })).toBeVisible()

    // The first visit installs the service worker; it serves the next ones.
    // (as strings: e2e is typed without the DOM library)
    await page.evaluate('navigator.serviceWorker.ready.then(() => true)')
    await page.reload()
    await page.waitForFunction('navigator.serviceWorker.controller !== null')
    await expect(page.getByRole('link', { name: /Les Misérables/ })).toBeVisible()

    await context.setOffline(true)
    await page.reload()
    await expect(page.getByRole('heading', { name: 'My entries' })).toBeVisible()
    await expect(page.getByRole('status').filter({ hasText: 'No connection' })).toBeVisible()
    await page.getByRole('link', { name: /Les Misérables/ }).click()
    await expect(page.getByRole('heading', { name: 'Les Misérables' })).toBeVisible()

    await context.setOffline(false)
    await expect(page.getByText('No connection')).toBeHidden()
  })
})
