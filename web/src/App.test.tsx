import { QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { createMemoryRouter, RouterProvider } from 'react-router'
import i18n from './i18n'
import { createQueryClient } from './queryClient'
import { routes } from './routes'
import { API, server } from './test/server'

function renderAt(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  return render(
    <QueryClientProvider client={createQueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  )
}

describe('app shell', () => {
  beforeEach(() => i18n.changeLanguage('en'))

  it('shows that the server is reachable', async () => {
    server.use(http.get(`${API}/health/`, () => HttpResponse.json({ status: 'ok' })))
    renderAt('/')
    expect(await screen.findByText('Server: reachable')).toBeInTheDocument()
  })

  it('shows that the server is unreachable', async () => {
    server.use(http.get(`${API}/health/`, () => HttpResponse.json({}, { status: 404 })))
    renderAt('/')
    expect(await screen.findByText('Server: unreachable')).toBeInTheDocument()
  })

  it('is translated into French', async () => {
    server.use(http.get(`${API}/health/`, () => HttpResponse.json({ status: 'ok' })))
    await i18n.changeLanguage('fr')
    renderAt('/about')
    expect(screen.getByRole('heading', { name: 'À propos' })).toBeInTheDocument()
  })

  it('has a not found page', () => {
    server.use(http.get(`${API}/health/`, () => HttpResponse.json({ status: 'ok' })))
    renderAt('/nowhere')
    expect(screen.getByRole('heading', { name: 'Page not found' })).toBeInTheDocument()
  })
})
