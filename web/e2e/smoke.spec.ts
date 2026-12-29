import { expect, test } from '@playwright/test'

test.beforeEach(async ({ page }) => {
  await page.route('**/api/v1/health/', (route) => route.fulfill({ json: { status: 'ok' } }))
})

test('home page reaches the server and announces the work types', async ({ page }) => {
  const request = page.waitForRequest('**/api/v1/health/')
  await page.goto('/')
  expect((await request).headers()['x-vulubu-types']).toBe('book,film,series,video')
  await expect(page.getByRole('status')).toHaveAttribute('data-status', 'ok')
})

test('client-side routes work on reload', async ({ page }) => {
  await page.goto('/about')
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  await expect(page.getByText(/\(\w+\)/)).toBeVisible()
})
