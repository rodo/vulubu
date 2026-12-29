import { QueryClientProvider } from '@tanstack/react-query'
import { render } from '@testing-library/react'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { createApiClient } from '../api/client'
import { AuthProvider } from '../auth/AuthProvider'
import { AuthSession } from '../auth/session'
import { EntriesProvider } from '../entries/EntriesProvider'
import { EntriesRepository } from '../entries/repository'
import { createQueryClient } from '../queryClient'
import { routes } from '../routes'
import { freshDB } from './fixtures'
import { API } from './server'

/** The whole app at `path`, against the mocked API, with its own session and IndexedDB. */
export function renderApp(path: string) {
  const client = createApiClient(API)
  const session = new AuthSession(client, localStorage)
  const repository = new EntriesRepository(client, freshDB())
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(
    <QueryClientProvider client={createQueryClient()}>
      <AuthProvider session={session}>
        <EntriesProvider repository={repository}>
          <RouterProvider router={router} />
        </EntriesProvider>
      </AuthProvider>
    </QueryClientProvider>,
  )
  return { router, session, repository }
}
