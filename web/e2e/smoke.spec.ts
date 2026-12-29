import { expect, test, type Page } from '@playwright/test'

const me = {
  email: 'ana@example.org',
  email_verified: true,
  pseudo: 'ana',
  bio: '',
  avatar_url: null,
  default_visibility: 'private',
  language: 'en',
  date_joined: '2026-12-01T10:00:00Z',
  is_staff: false,
  has_password: true,
}

/** An unsigned JWT that expires in 15 minutes (the web app only reads `exp`). */
function jwt(): string {
  const encode = (value: object) => Buffer.from(JSON.stringify(value)).toString('base64url')
  return `${encode({ alg: 'none' })}.${encode({ exp: Math.floor(Date.now() / 1000) + 900 })}.sig`
}

/** Mocked API: never the real server. */
async function mockApi(page: Page) {
  const seen = { types: [] as (string | undefined)[], logout: 0 }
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
  await page.route('**/api/v1/me/', (route) => {
    seen.types.push(route.request().headers()['x-vulubu-types'])
    return route.request().headers()['authorization']
      ? route.fulfill({ json: me })
      : route.fulfill({ status: 401, json: { detail: 'no', code: 'not_authenticated' } })
  })
  return seen
}

test('log in, stay logged in after a reload, log out', async ({ page }) => {
  const seen = await mockApi(page)
  await page.goto('/')
  await expect(page).toHaveURL(/\/login$/)

  await page.getByLabel('E-mail address').fill('ana@example.org')
  await page.getByLabel('Password').fill('secret')
  await page.getByRole('button', { name: 'Log in' }).click()
  await expect(page.getByRole('heading', { name: 'Hello ana' })).toBeVisible()
  expect(seen.types[0]).toBe('book,film,series,video')

  await page.reload()
  await expect(page.getByRole('heading', { name: 'Hello ana' })).toBeVisible()

  await page.getByRole('button', { name: 'Log out' }).click()
  await expect(page.getByRole('heading', { name: 'Log in' })).toBeVisible()
  expect(seen.logout).toBe(1)
})

test('client-side routes work on reload', async ({ page }) => {
  await page.goto('/about')
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  await expect(page.getByText(/\(\w+\)/)).toBeVisible()
})
