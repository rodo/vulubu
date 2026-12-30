import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'

export const API = 'http://localhost/api/v1'

/**
 * Mocked API for the tests: never the real server (CLAUDE.md). The menu reads the badge of
 * pending recommendations on every page: none by default, a test may answer otherwise.
 */
export const server = setupServer(
  http.get(`${API}/recommendations/count/`, () => HttpResponse.json({ pending: 0 })),
)
