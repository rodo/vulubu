import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../../auth/session'
import type { BorrowedLoan } from '../../entries/borrowed'
import { borrowedBooks, openBorrowed } from '../../entries/borrowed'
import type { Entry } from '../../entries/types'
import i18n from '../../i18n'
import { fakeJwt } from '../../test/jwt'
import { makeEntry, makeWork } from '../../test/fixtures'
import { renderApp } from '../../test/render'
import { API, server } from '../../test/server'

/* Issue #170: the books my friends lent me. */

const dune = makeWork({ id: 'w-dune', type: 'book', title: 'Dune' })
const hyperion = makeWork({ id: 'w-hyp', type: 'book', title: 'Hyperion' })
const solaris = makeWork({ id: 'w-sol', type: 'book', title: 'Solaris' })

const lent: BorrowedLoan = {
  id: 'l1',
  lender: { pseudo: 'ana', avatar_url: null },
  work: dune,
  entry_id: 'e1',
  lent_on: '2026-12-01',
  returned_on: null,
}
const gone: BorrowedLoan = {
  id: 'l2',
  lender: null,
  work: hyperion,
  entry_id: null,
  lent_on: '2026-11-20',
  returned_on: null,
}
const back: BorrowedLoan = {
  id: 'l3',
  lender: { pseudo: 'bob', avatar_url: null },
  work: solaris,
  entry_id: null,
  lent_on: '2026-10-01',
  returned_on: '2026-10-20',
}

function serve(entries: Entry[], borrowed: BorrowedLoan[], puts: Record<string, unknown>[] = []) {
  server.use(
    http.post(`${API}/auth/token/refresh/`, () =>
      HttpResponse.json({ access: fakeJwt(900), refresh: 'r2' }),
    ),
    http.get(`${API}/entries/`, () =>
      HttpResponse.json({ results: entries, cursor: 'T1', next: null }),
    ),
    http.get(`${API}/me/`, () =>
      HttpResponse.json({ pseudo: 'moi', default_visibility: 'friends' }),
    ),
    http.get(`${API}/me/borrowed/`, () => HttpResponse.json(borrowed)),
    http.put(`${API}/entries/:id/`, async ({ request, params }) => {
      const body = (await request.json()) as Record<string, unknown>
      puts.push(body)
      return HttpResponse.json(
        makeEntry({ ...body, id: String(params.id) } as Partial<Entry>, hyperion),
      )
    }),
  )
}

describe('Borrowed books', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  it('shows on my entry who lent me the book, without "I got it back"', async () => {
    serve([makeEntry({ id: 'e1' }, dune)], [lent])
    renderApp('/entries/e1')
    expect(await screen.findByText(/Lent by ana since/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'I got it back' })).not.toBeInTheDocument()
  })

  it('says nothing once the book is back', async () => {
    serve([makeEntry({ id: 'e1' }, dune)], [{ ...lent, returned_on: '2026-12-20' }])
    renderApp('/entries/e1')
    await screen.findByRole('heading', { name: 'Dune' })
    await screen.findByRole('button', { name: 'Lend' })
    expect(screen.queryByText(/Lent by/)).not.toBeInTheDocument()
  })

  it('lists them, current then returned, and adds a book I have no entry for', async () => {
    const puts: Record<string, unknown>[] = []
    serve([makeEntry({ id: 'e1' }, dune)], [lent, gone, back], puts)
    const user = userEvent.setup()
    renderApp('/profile/loans')
    expect(await screen.findByRole('button', { name: 'Borrowed' })).toHaveAttribute(
      'aria-pressed',
      'true',
    )
    const current = within(await screen.findByRole('list', { name: 'Borrowed now' }))
    expect(current.getByText(/From ana since/)).toBeInTheDocument()
    expect(current.getByText(/From a deleted account since/)).toBeInTheDocument()
    const returned = within(screen.getByRole('list', { name: 'Returned' }))
    expect(returned.getByText(/From bob, from/)).toBeInTheDocument()
    expect(returned.getByRole('link', { name: /Solaris/ })).toHaveAttribute('href', '/works/w-sol')

    const hyperionItem = within(current.getByRole('link', { name: /Hyperion/ }).closest('li')!)
    await user.click(await hyperionItem.findByRole('button', { name: '+ To read' }))
    // Now in my vulubu: the book opens my new entry.
    await vi.waitFor(() =>
      expect(current.getByRole('link', { name: /Hyperion/ }).getAttribute('href')).toMatch(
        /^\/entries\//,
      ),
    )
    expect(puts).toEqual([expect.objectContaining({ work_id: 'w-hyp', status: 'planned' })])

    await user.click(current.getByRole('link', { name: /Dune/ }))
    expect(await screen.findByText(/Lent by ana since/)).toBeInTheDocument()
  })

  it('says when no friend lent me a book', async () => {
    serve([], [])
    renderApp('/profile/loans')
    expect(await screen.findByText('No friend has lent you a book yet.')).toBeInTheDocument()
  })
})

describe('Borrowed helpers', () => {
  it('finds the open loan of a work and splits current from returned', () => {
    expect(openBorrowed([back, lent], 'w-dune')?.id).toBe('l1')
    expect(openBorrowed([back], 'w-sol')).toBeNull()
    const { current, returned } = borrowedBooks([lent, gone, back])
    expect(current.map((loan) => loan.id)).toEqual(['l1', 'l2'])
    expect(returned.map((loan) => loan.id)).toEqual(['l3'])
  })
})

describe('Loans screen', () => {
  it('opens from the profile on the Borrowed tab, then shows the Lent tab', async () => {
    serve([], [])
    const user = userEvent.setup()
    renderApp('/profile')
    await user.click(await screen.findByRole('link', { name: 'Lent and borrowed books' }))
    expect(await screen.findByText('No friend has lent you a book yet.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Lent' }))
    expect(await screen.findByText(/You have not lent any book yet/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Lent' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('sends the former addresses to their tab', async () => {
    serve([], [])
    renderApp('/profile/lent-books')
    expect(await screen.findByText(/You have not lent any book yet/)).toBeInTheDocument()
  })
})
