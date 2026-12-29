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
  created_at: '2026-11-02T10:00:00Z',
  updated_at: '2026-11-02T10:00:00Z',
  deleted: false,
  deleted_at: null,
}

/** Mocked API: never the real server. */
async function mockApi(page: Page) {
  const seen = { types: [] as (string | undefined)[], logout: 0, put: null as unknown }
  // The sync: `entries/`, with or without `?since=` / `&after=`.
  await page.route(
    (url) => url.pathname === '/api/v1/entries/',
    (route) => {
      seen.types.push(route.request().headers()['x-vulubu-types'])
      return route.request().headers()['authorization']
        ? route.fulfill({ json: { results: [entry], cursor: '2026-11-02T10:00:00Z', next: null } })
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
  expect(seen.types[0]).toBe('book,film,series,video')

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

test('client-side routes work on reload', async ({ page }) => {
  await page.goto('/about')
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  await expect(page.getByText(/\(\w+\)/)).toBeVisible()
})
