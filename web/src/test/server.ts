import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'

export const API = 'http://localhost/api/v1'

/**
 * Mocked API for the tests: never the real server (CLAUDE.md). The menu reads the badges of
 * pending recommendations and friend requests on every page: none by default, nor books lent
 * to me; a test may answer otherwise.
 */
export const server = setupServer(
  http.get(`${API}/recommendations/count/`, () => HttpResponse.json({ pending: 0 })),
  http.get(`${API}/me/friend-requests/count/`, () => HttpResponse.json({ pending: 0 })),
  // Issue #170: the detail of a book asks whether a friend lent it to me.
  http.get(`${API}/me/borrowed/`, () => HttpResponse.json([])),
)
