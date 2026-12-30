import { defineConfig, devices } from '@playwright/test'

const PORT = 4173

// End-to-end tests run against the production build (`vite preview`), with the
// API mocked in each test (page.route): never the real server (CLAUDE.md).
// WebKit is the closest to Safari on iOS, where every browser uses WebKit.
export default defineConfig({
  testDir: 'e2e',
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? [['list'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL: `http://localhost:${PORT}`,
    trace: 'retain-on-failure',
    // Without a service worker, page.route() sees every request; the offline
    // scenario turns it on (e2e/smoke.spec.ts).
    serviceWorkers: 'block',
  },
  projects: [
    { name: 'iphone', use: { ...devices['iPhone 15'] } },
    { name: 'chromium', use: { ...devices['Desktop Chrome'] } },
  ],
  webServer: {
    command: `npm run build && npm run preview -- --port ${PORT} --strictPort`,
    port: PORT,
    reuseExistingServer: !process.env.CI,
  },
})
