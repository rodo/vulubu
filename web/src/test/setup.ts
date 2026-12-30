import 'fake-indexeddb/auto'
import '@testing-library/jest-dom/vitest'
import { cleanup, configure } from '@testing-library/react'
import { server } from './server'
import '../i18n'

// The service worker is registered by vite-plugin-pwa's virtual module: none in jsdom.
// src/pwa/pwa.test.tsx gives it a new version waiting.
vi.mock('virtual:pwa-register/react', () => ({
  useRegisterSW: vi.fn(() => ({
    needRefresh: [false, vi.fn()],
    offlineReady: [false, vi.fn()],
    updateServiceWorker: vi.fn(),
  })),
}))

// findBy… waits 1 s by default: too short when every test file runs at once (CI is slower).
// A test that passes is no slower, findBy returns as soon as the element shows.
configure({ asyncUtilTimeout: 3000 })

beforeAll(() => server.listen({ onUnhandledFrame: 'error' }))
afterEach(() => {
  server.resetHandlers()
  cleanup()
})
afterAll(() => server.close())
