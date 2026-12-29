import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../../auth/session'
import i18n from '../../i18n'
import { fakeJwt } from '../../test/jwt'
import { renderApp } from '../../test/render'
import { API, server } from '../../test/server'

// jsdom has no camera: a stand-in scanner that "reads" the code of the button pressed.
vi.mock('../../scan/Scanner', () => ({
  Scanner: ({ onCode, onClose }: { onCode: (text: string) => void; onClose: () => void }) => (
    <div role="dialog" aria-label="Scanner">
      <button onClick={() => onCode('9782070360246')}>read a book</button>
      <button onClick={() => onCode('4006381333931')}>read a product</button>
      <button onClick={onClose}>close</button>
    </div>
  ),
}))

const support = vi.hoisted(() => ({ camera: true }))
vi.mock('../../scan/support', () => ({ canScan: () => support.camera }))

function serve() {
  const queries: URLSearchParams[] = []
  server.use(
    http.post(`${API}/auth/token/refresh/`, () =>
      HttpResponse.json({ access: fakeJwt(900), refresh: 'r2' }),
    ),
    http.get(`${API}/entries/`, () => HttpResponse.json({ results: [], cursor: null, next: null })),
    http.get(`${API}/works/lookup/`, ({ request }) => {
      queries.push(new URL(request.url).searchParams)
      return HttpResponse.json({ local: [], external: [], provider: null, providers_failed: false })
    }),
  )
  return queries
}

describe('Barcode scan (OEU-3)', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    support.camera = true
    await i18n.changeLanguage('en')
  })

  it('searches a book code as its ISBN, and offers the manual form with it if unknown', async () => {
    const queries = serve()
    const user = userEvent.setup()
    const { router } = renderApp('/add')
    await user.click(await screen.findByRole('button', { name: 'Scan a barcode' }))
    await user.click(screen.getByRole('button', { name: 'read a book' }))
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(await screen.findByText('Nothing found.')).toBeInTheDocument()
    expect(Object.fromEntries(queries[0]!)).toEqual({ type: 'book', isbn: '9782070360246' })
    expect(screen.getByLabelText('ISBN')).toHaveValue('9782070360246')
    await user.click(screen.getByRole('link', { name: 'Not found? Enter it manually' }))
    expect(router.state.location.search).toBe('?type=book&isbn=9782070360246')
  })

  it('says when the code is not a book, and searches nothing', async () => {
    const queries = serve()
    const user = userEvent.setup()
    renderApp('/add')
    await user.click(await screen.findByRole('button', { name: 'Scan a barcode' }))
    await user.click(screen.getByRole('button', { name: 'read a product' }))
    expect(screen.getByRole('alert')).toHaveTextContent('This is not a book code.')
    expect(queries).toHaveLength(0)
  })

  it('hides the button without a usable camera: the ISBN field stays', async () => {
    support.camera = false
    serve()
    renderApp('/add')
    expect(await screen.findByLabelText('ISBN')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Scan a barcode' })).toBeNull()
  })

  it('has no scan for a film', async () => {
    serve()
    renderApp('/add?type=film')
    await screen.findByLabelText('Title')
    expect(screen.queryByRole('button', { name: 'Scan a barcode' })).toBeNull()
  })
})
