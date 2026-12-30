import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../auth/session'
import i18n from '../i18n'
import { fakeJwt } from '../test/jwt'
import { makeEntry, makeWork } from '../test/fixtures'
import { renderApp } from '../test/render'
import { API, server } from '../test/server'

const book = makeWork({
  id: 'w-book',
  type: 'book',
  title: 'Dune',
  year: 1965,
  details: { authors: ['Frank Herbert'], publisher: 'Chilton' },
})
// Any status may be shared; the review never goes in the message.
const planned = makeEntry({ id: 'e-book', status: 'planned', review: 'Private' }, book)

function serve(share: () => Response) {
  server.use(
    http.post(`${API}/auth/token/refresh/`, () =>
      HttpResponse.json({ access: fakeJwt(900), refresh: 'r2' }),
    ),
    http.get(`${API}/entries/`, () =>
      HttpResponse.json({ results: [planned], cursor: 'T1', next: null }),
    ),
    http.post(`${API}/entries/e-book/share/`, share),
  )
}

const LINK = 'https://vulubu.test/s/Ab3dEf7h/'

describe('Share a work outside vulubu (SOC-12)', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    Reflect.deleteProperty(navigator, 'share')
  })

  it('opens the share sheet with the message and a new public link', async () => {
    const share = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'share', { value: share, configurable: true })
    serve(() =>
      HttpResponse.json({ url: LINK, expires_at: '2027-01-29T00:00:00Z' }, { status: 201 }),
    )
    const user = userEvent.setup()
    renderApp('/entries/e-book')
    await user.click(await screen.findByRole('button', { name: 'Share' }))
    await waitFor(() =>
      expect(share).toHaveBeenCalledWith({
        text: `« Dune » by Frank Herbert (Chilton, 1965)\n${LINK}`,
      }),
    )
  })

  it('asks for a second tap when Safari refuses the sheet after the network round trip', async () => {
    const share = vi
      .fn()
      .mockRejectedValueOnce(new DOMException('No user gesture', 'NotAllowedError'))
      .mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'share', { value: share, configurable: true })
    serve(() =>
      HttpResponse.json({ url: LINK, expires_at: '2027-01-29T00:00:00Z' }, { status: 201 }),
    )
    const user = userEvent.setup()
    renderApp('/entries/e-book')
    await user.click(await screen.findByRole('button', { name: 'Share' }))
    await user.click(await screen.findByRole('button', { name: 'Send the message' }))
    expect(share).toHaveBeenCalledTimes(2)
    expect(share).toHaveBeenLastCalledWith({
      text: `« Dune » by Frank Herbert (Chilton, 1965)\n${LINK}`,
    })
    expect(await screen.findByRole('button', { name: 'Share' })).toBeInTheDocument()
  })

  it('copies the message when the sheet is refused even on the second tap', async () => {
    const share = vi.fn().mockRejectedValue(new DOMException('Blocked', 'NotAllowedError'))
    Object.defineProperty(navigator, 'share', { value: share, configurable: true })
    serve(() =>
      HttpResponse.json({ url: LINK, expires_at: '2027-01-29T00:00:00Z' }, { status: 201 }),
    )
    const user = userEvent.setup() // after it: user-event stubs the clipboard
    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true })
    renderApp('/entries/e-book')
    await user.click(await screen.findByRole('button', { name: 'Share' }))
    await user.click(await screen.findByRole('button', { name: 'Send the message' }))
    await waitFor(() =>
      expect(writeText).toHaveBeenCalledWith(`« Dune » by Frank Herbert (Chilton, 1965)\n${LINK}`),
    )
    expect(share).toHaveBeenCalledTimes(2)
    expect(screen.getByRole('button', { name: 'Share' })).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('Message copied.')
  })

  it('shows the message in the page when nothing can share, copy or prompt', async () => {
    const share = vi.fn().mockRejectedValue(new DOMException('Blocked', 'NotAllowedError'))
    Object.defineProperty(navigator, 'share', { value: share, configurable: true })
    serve(() =>
      HttpResponse.json({ url: LINK, expires_at: '2027-01-29T00:00:00Z' }, { status: 201 }),
    )
    const user = userEvent.setup()
    const writeText = vi.fn().mockRejectedValue(new DOMException('Blocked', 'NotAllowedError'))
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true })
    vi.stubGlobal('prompt', vi.fn().mockReturnValue(null))
    renderApp('/entries/e-book')
    await user.click(await screen.findByRole('button', { name: 'Share' }))
    await user.click(await screen.findByRole('button', { name: 'Send the message' }))
    expect(await screen.findByRole('textbox', { name: 'Copy this message:' })).toHaveValue(
      `« Dune » by Frank Herbert (Chilton, 1965)\n${LINK}`,
    )
  })

  it('offers WhatsApp next to Copy where there is no share sheet (issue #127)', async () => {
    const tab = { opener: {} as unknown, location: { href: 'about:blank' } }
    const open = vi.fn().mockReturnValue(tab)
    vi.stubGlobal('open', open)
    serve(() =>
      HttpResponse.json({ url: LINK, expires_at: '2027-01-29T00:00:00Z' }, { status: 201 }),
    )
    const user = userEvent.setup()
    renderApp('/entries/e-book')
    await user.click(await screen.findByRole('button', { name: 'WhatsApp' }))
    expect(open).toHaveBeenCalledWith('about:blank', '_blank') // during the tap: no pop-up block
    await waitFor(() =>
      expect(tab.location.href).toBe(
        'https://wa.me/?text=' +
          encodeURIComponent(`« Dune » by Frank Herbert (Chilton, 1965)\n${LINK}`),
      ),
    )
    expect(tab.opener).toBeNull()
    expect(screen.getByRole('button', { name: 'Copy message' })).toBeInTheDocument()
  })

  it('copies the message when the WhatsApp tab is blocked', async () => {
    vi.stubGlobal('open', vi.fn().mockReturnValue(null))
    serve(() =>
      HttpResponse.json({ url: LINK, expires_at: '2027-01-29T00:00:00Z' }, { status: 201 }),
    )
    const user = userEvent.setup()
    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true })
    renderApp('/entries/e-book')
    await user.click(await screen.findByRole('button', { name: 'WhatsApp' }))
    await waitFor(() =>
      expect(writeText).toHaveBeenCalledWith(`« Dune » by Frank Herbert (Chilton, 1965)\n${LINK}`),
    )
  })

  it('no WhatsApp button when the share sheet exists: it lists WhatsApp itself', async () => {
    Object.defineProperty(navigator, 'share', { value: vi.fn(), configurable: true })
    serve(() =>
      HttpResponse.json({ url: LINK, expires_at: '2027-01-29T00:00:00Z' }, { status: 201 }),
    )
    renderApp('/entries/e-book')
    await screen.findByRole('button', { name: 'Share' })
    expect(screen.queryByRole('button', { name: 'WhatsApp' })).toBeNull()
  })

  it('closing the sheet changes nothing', async () => {
    const share = vi.fn().mockRejectedValue(new DOMException('Cancelled', 'AbortError'))
    Object.defineProperty(navigator, 'share', { value: share, configurable: true })
    serve(() =>
      HttpResponse.json({ url: LINK, expires_at: '2027-01-29T00:00:00Z' }, { status: 201 }),
    )
    const user = userEvent.setup()
    renderApp('/entries/e-book')
    await user.click(await screen.findByRole('button', { name: 'Share' }))
    await waitFor(() => expect(share).toHaveBeenCalledTimes(1))
    expect(screen.queryByRole('button', { name: 'Send the message' })).toBeNull()
  })

  it('copies the message where there is no share sheet, without the link when it fails', async () => {
    serve(() => HttpResponse.json({ detail: 'Not found.' }, { status: 404 }))
    const user = userEvent.setup() // after it: user-event stubs the clipboard
    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true })
    renderApp('/entries/e-book')
    await user.click(await screen.findByRole('button', { name: 'Copy message' }))
    await waitFor(() =>
      expect(writeText).toHaveBeenCalledWith('« Dune » by Frank Herbert (Chilton, 1965)'),
    )
    expect(await screen.findByRole('status')).toHaveTextContent(
      'Message copied. The link to the work needs a connection',
    )
  })
})
