import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../../auth/session'
import i18n from '../../i18n'
import { fakeJwt } from '../../test/jwt'
import { makeEntry, makeWork } from '../../test/fixtures'
import { renderApp } from '../../test/render'
import { API, server } from '../../test/server'
import type { Entry } from '../../entries/types'

const book = makeWork({
  id: 'w-book',
  type: 'book',
  title: 'Les Misérables',
  people: ['Victor Hugo'],
  details: { isbn13: '9782070360246', publisher: 'Gallimard', collection: 'Folio', kind: 'novel' },
})
const series = makeWork({
  id: 'w-series',
  type: 'series',
  title: 'Twin Peaks',
  people: ['David Lynch'],
  details: { season_count: 3 },
})

function serve(entries: Entry[]) {
  server.use(
    http.post(`${API}/auth/token/refresh/`, () =>
      HttpResponse.json({ access: fakeJwt(900), refresh: 'r2' }),
    ),
    http.get(`${API}/entries/`, () =>
      HttpResponse.json({ results: entries, cursor: 'T1', next: null }),
    ),
  )
}

const read = makeEntry(
  {
    id: 'e-book',
    status: 'finished',
    finished_on: '2026-11-02',
    rating_objective: 5,
    rating_personal: 0,
    review: 'Long, but <b>so</b> good.',
    shared_note: 'A must.',
    tags: ['classic'],
    visibility: 'friends',
    top_rank: 1,
  },
  book,
)
const watching = makeEntry({ id: 'e-series', status: 'in_progress', seasons_watched: [1] }, series)

describe('My entries', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  it('lists my entries, newest first, with type buttons and status filters', async () => {
    serve([read, watching])
    const user = userEvent.setup()
    renderApp('/')
    await screen.findByRole('link', { name: /Les Misérables/ })
    const links = screen
      .getAllByRole('link')
      .filter((link) => link.getAttribute('href')?.startsWith('/entries/'))
    expect(links.map((link) => link.textContent)).toEqual([
      expect.stringContaining('Twin Peaks'),
      expect.stringContaining('Les Misérables'),
    ])
    expect(screen.getByText('2 entries')).toBeInTheDocument()
    // Never "not rated" for 0: two rows, the personal one empty.
    expect(screen.getByRole('img', { name: 'Personal rating: 0 out of 5' })).toBeInTheDocument()

    // Issue #96: one button per type, all of them pressed the first time, no "All".
    const types = within(screen.getByRole('group', { name: 'Type' }))
    const statuses = within(screen.getByRole('group', { name: 'Status' }))
    expect(types.queryByRole('button', { name: 'All' })).toBeNull()
    for (const name of ['Books', 'Films', 'Series', 'Videos', 'Shows']) {
      expect(types.getByRole('button', { name, pressed: true })).toBeInTheDocument()
    }
    expect(statuses.getByRole('button', { name: 'Finished' })).toBeInTheDocument() // neutral
    for (const name of ['Films', 'Series', 'Videos', 'Shows']) {
      await user.click(types.getByRole('button', { name }))
    }
    expect(screen.getByText('1 entry')).toBeInTheDocument()
    expect(statuses.getByRole('button', { name: 'Read' })).toBeInTheDocument() // the book labels
    // The last pressed button cannot be released.
    await user.click(types.getByRole('button', { name: 'Books' }))
    expect(types.getByRole('button', { name: 'Books', pressed: true })).toBeInTheDocument()
    expect(localStorage.getItem('vulubu.entryTypes')).toBe('book')
    await user.click(types.getByRole('button', { name: 'Series' }))
    await user.click(types.getByRole('button', { name: 'Books' }))
    expect(screen.queryByRole('link', { name: /Les Misérables/ })).toBeNull()
    await user.click(types.getByRole('button', { name: 'Books' }))
    await user.click(statuses.getByRole('button', { name: 'In progress' }))
    expect(screen.queryByRole('link', { name: /Les Misérables/ })).toBeNull()
    expect(screen.getByRole('link', { name: /Twin Peaks/ })).toBeInTheDocument()
  })

  it('keeps the pressed types in this browser, and a long press keeps one type alone', async () => {
    localStorage.setItem('vulubu.entryTypes', 'series')
    serve([read, watching])
    const user = userEvent.setup()
    renderApp('/')
    await screen.findByRole('link', { name: /Twin Peaks/ })
    expect(screen.queryByRole('link', { name: /Les Misérables/ })).toBeNull()
    const types = within(screen.getByRole('group', { name: 'Type' }))
    expect(types.getByRole('button', { name: 'Books', pressed: false })).toBeInTheDocument()
    // Long press on Series, alone already: all of them again.
    await user.pointer({
      keys: '[MouseLeft>]',
      target: types.getByRole('button', { name: 'Series' }),
    })
    await new Promise((resolve) => setTimeout(resolve, 600))
    await user.pointer({ keys: '[/MouseLeft]' })
    expect(await screen.findByRole('link', { name: /Les Misérables/ })).toBeInTheDocument()
    expect(types.getByRole('button', { name: 'Series', pressed: true })).toBeInTheDocument()
    expect(localStorage.getItem('vulubu.entryTypes')).toBe('book,film,series,video,show')
    // Long press on Books: Books alone.
    await user.pointer({
      keys: '[MouseLeft>]',
      target: types.getByRole('button', { name: 'Books' }),
    })
    await new Promise((resolve) => setTimeout(resolve, 600))
    await user.pointer({ keys: '[/MouseLeft]' })
    expect(types.getByRole('button', { name: 'Series', pressed: false })).toBeInTheDocument()
    expect(types.getByRole('button', { name: 'Books', pressed: true })).toBeInTheDocument()
  })

  it('opens a tag with every type pressed, whatever types were stored', async () => {
    localStorage.setItem('vulubu.entryTypes', 'film')
    serve([read])
    const user = userEvent.setup()
    renderApp('/entries/e-book')
    await user.click(await screen.findByRole('link', { name: 'classic' }))
    expect(await screen.findByRole('link', { name: /Les Misérables/ })).toBeInTheDocument()
    const types = within(screen.getByRole('group', { name: 'Type' }))
    expect(types.getByRole('button', { name: 'Films', pressed: true })).toBeInTheDocument()
    expect(types.getByRole('button', { name: 'Books', pressed: true })).toBeInTheDocument()
    expect(localStorage.getItem('vulubu.entryTypes')).toBe('book,film,series,video,show')
  })

  it('draws an artwork when the work has none, never a broken image', async () => {
    serve([read])
    renderApp('/')
    const tile = await screen.findByTestId('generated-artwork')
    expect(tile).toHaveTextContent('Les Misérables')
  })

  it('says so when there is no entry yet', async () => {
    serve([])
    renderApp('/')
    expect(await screen.findByText(/No entries yet/)).toBeInTheDocument()
  })

  it('shows the detail: ratings, private review as text, specifics, bookshops', async () => {
    serve([read])
    renderApp('/entries/e-book')
    expect(await screen.findByRole('heading', { name: 'Les Misérables' })).toBeInTheDocument()
    expect(screen.getByText('Read · Nov 2, 2026')).toBeInTheDocument()
    expect(screen.getByRole('img', { name: 'Objective rating: 5 out of 5' })).toBeInTheDocument()
    expect(screen.getByText('Visible to you only.')).toBeInTheDocument()
    expect(screen.getByText('Long, but <b>so</b> good.')).toBeInTheDocument() // never HTML
    expect(screen.getByText('Novel · Gallimard · Folio')).toBeInTheDocument()
    expect(screen.getByText('Friends')).toBeInTheDocument()
    const shop = screen.getByRole('link', { name: 'Place des Libraires' })
    expect(shop).toHaveAttribute('href', 'https://www.placedeslibraires.fr/livre/9782070360246')
    expect(shop).toHaveAttribute('target', '_blank')
    expect(shop).toHaveAttribute('rel', 'noopener noreferrer')
  })

  it('says when the entry does not exist', async () => {
    serve([])
    renderApp('/entries/nope')
    expect(await screen.findByRole('heading', { name: 'Entry not found' })).toBeInTheDocument()
  })

  it('edits an entry: PUT with every field, the untouched ones kept', async () => {
    serve([read])
    let body: Record<string, unknown> = {}
    server.use(
      http.put(`${API}/entries/e-book/`, async ({ request }) => {
        body = (await request.json()) as Record<string, unknown>
        return HttpResponse.json({ ...read, ...body, updated_at: '2026-12-29T10:00:00Z' })
      }),
    )
    const user = userEvent.setup()
    const { router } = renderApp('/entries/e-book/edit')
    await screen.findByRole('heading', { name: 'Edit: Les Misérables' })
    await user.click(screen.getByRole('button', { name: '3 out of 5 hearts' }))
    await user.selectOptions(screen.getByLabelText('Format'), 'audio')
    await user.type(screen.getByLabelText('Tags'), 'Hugo{Enter}')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    await vi.waitFor(() => expect(router.state.location.pathname).toBe('/entries/e-book'))
    expect(body).toEqual({
      work_id: 'w-book',
      status: 'finished',
      finished_on: '2026-11-02',
      rating_objective: 5,
      rating_personal: 3,
      review: 'Long, but <b>so</b> good.',
      shared_note: 'A must.',
      quote: '',
      visibility: 'friends',
      tags: ['classic', 'Hugo'],
      top_rank: 1,
      book_format: 'audio',
    })
  })

  it('clears the end date of a planned entry, and refuses a future date', async () => {
    serve([read])
    const user = userEvent.setup()
    renderApp('/entries/e-book/edit')
    const date = await screen.findByLabelText('End date')
    await user.clear(date)
    await user.type(date, '2999-01-01')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    expect(await screen.findByText('The end date cannot be in the future.')).toBeInTheDocument()
    await user.selectOptions(screen.getByLabelText('Status'), 'planned')
    expect(screen.queryByLabelText('End date')).toBeNull()
  })

  it('shows the errors of the server on the form', async () => {
    serve([watching])
    server.use(
      http.put(`${API}/entries/e-series/`, () =>
        HttpResponse.json(
          {
            detail: 'Invalid input.',
            code: 'invalid',
            errors: { seasons_watched: ['This series has 3 seasons.'] },
          },
          { status: 400 },
        ),
      ),
    )
    const user = userEvent.setup()
    renderApp('/entries/e-series/edit')
    await user.click(await screen.findByRole('checkbox', { name: '3' }))
    expect(screen.getByRole('checkbox', { name: '1' })).toBeChecked()
    expect(screen.queryByLabelText('Format')).toBeNull() // a book field
    await user.click(screen.getByRole('button', { name: 'Save' }))
    expect(await screen.findByText('This series has 3 seasons.')).toBeInTheDocument()
  })

  it('deletes after confirmation', async () => {
    serve([read])
    let deleted = false
    server.use(
      http.delete(`${API}/entries/e-book/`, () => {
        deleted = true
        return new HttpResponse(null, { status: 204 })
      }),
    )
    const user = userEvent.setup()
    const { router } = renderApp('/entries/e-book')
    await user.click(await screen.findByRole('button', { name: 'Delete' }))
    expect(screen.getByText('Delete this entry? This cannot be undone.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Delete' }))
    await vi.waitFor(() => expect(router.state.location.pathname).toBe('/'))
    expect(deleted).toBe(true)
  })

  it('disables writes offline, with a message', async () => {
    serve([read])
    const online = vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false)
    renderApp('/entries/e-book')
    await screen.findByRole('heading', { name: 'Les Misérables' })
    expect(screen.getByText(/You are offline/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Edit' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Delete' })).toBeDisabled()
    online.mockRestore()
  })
})
