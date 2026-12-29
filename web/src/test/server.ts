import { setupServer } from 'msw/node'

export const API = 'http://localhost/api/v1'

/** Mocked API for the tests: never the real server (CLAUDE.md). */
export const server = setupServer()
