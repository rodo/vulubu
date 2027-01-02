import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { REFRESH_KEY } from '../../auth/session'
import { getBackBody, lendBody, lentBooks } from '../../entries/loans'
import type { Entry, EntryWrite } from '../../entries/types'
import i18n from '../../i18n'
import { fakeJwt } from '../../test/jwt'
import { makeEntry, makeWork } from '../../test/fixtures'
import { renderApp } from '../../test/render'
import { API, server } from '../../test/server'

/* FIC-8 (issue #160): one of my books lent to a friend, until I get it back. */

const book = makeWork({ id: 'w-book', type: 'book', title: 'Dune', people: ['Frank Herbert'] })
const film = makeWork({ id: 'w-film', type: 'film', title: 'Alien', people: ['Ridley Scott'] })

const ana = { pseudo: 'ana', avatar_url: null }
const past = { id: 'l0', borrower: null, lent_on: '2026-10-01', returned_on: '2026-10-20' }

function serve(entries: Entry[], puts: EntryWrite[] = []) {
  server.use(
    http.post(`${API}/auth/token/refresh/`, () =>
      HttpResponse.json({ access: fakeJwt(900), refresh: 'r2' }),
    ),
    http.get(`${API}/entries/`, () =>
      HttpResponse.json({ results: entries, cursor: 'T1', next: null }),
    ),
    http.get(`${API}/me/friends/`, () =>
      HttpResponse.json([
        { ...ana, already_recommended: false },
        { pseudo: 'bob', avatar_url: null, already_recommended: false },
      ]),
    ),
    http.put(`${API}/entries/:id/`, async ({ request, params }) => {
      const body = (await request.json()) as EntryWrite
      puts.push(body)
      const entry = entries.find((item) => item.id === params.id)!
      const loans = (body.loans ?? []).map((loan) => ({
        id: loan.id,
        borrower: loan.borrower ? { pseudo: loan.borrower, avatar_url: null } : null,
        lent_on: loan.lent_on,
        returned_on: loan.returned_on ?? null,
      }))
      return HttpResponse.json({
        ...entry,
        loans: loans.reverse(),
        updated_at: '2026-12-02T10:00:00Z',
      })
    }),
  )
}

describe('Loans', () => {
  beforeEach(async () => {
    localStorage.clear()
    localStorage.setItem(REFRESH_KEY, 'r1')
    await i18n.changeLanguage('en')
  })

  it('lends a book to a friend, then gets it back, keeping the entry as it is', async () => {
    const entry = makeEntry(
      { id: 'e1', status: 'finished', finished_on: '2026-11-02', tags: ['sf'], loans: [past] },
      book,
    )
    const puts: EntryWrite[] = []
    serve([entry], puts)
    const user = userEvent.setup()
    renderApp('/entries/e1')
    expect(await screen.findByText(/Lent to a deleted account from/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Lend' }))
    const picker = within(await screen.findByRole('group', { name: 'Lend to' }))
    await user.click(await picker.findByRole('button', { name: /bob/ }))
    expect(await screen.findByText(/Lent to bob since/)).toBeInTheDocument()
    expect(puts[0]).toMatchObject({ finished_on: '2026-11-02', tags: ['sf'] })
    expect(puts[0]!.loans).toEqual([
      { id: 'l0', borrower: null, lent_on: '2026-10-01', returned_on: '2026-10-20' },
      expect.objectContaining({ borrower: 'bob', returned_on: null }),
    ])

    await user.click(screen.getByRole('button', { name: 'I got it back' }))
    expect(await screen.findByRole('button', { name: 'Lend' })).toBeInTheDocument()
    expect(puts[1]!.loans!.every((loan) => loan.returned_on)).toBe(true)
    expect(screen.getByText(/Lent to bob from/)).toBeInTheDocument()
  })

  it('offers no loan for another type', async () => {
    serve([makeEntry({ id: 'e2' }, film)])
    renderApp('/entries/e2')
    await screen.findByRole('heading', { name: 'Alien' })
    expect(screen.queryByRole('button', { name: 'Lend' })).not.toBeInTheDocument()
  })

  it('lists my lent books, current then returned, each opening its entry', async () => {
    serve([
      makeEntry(
        {
          id: 'e1',
          loans: [{ id: 'l1', borrower: ana, lent_on: '2026-12-01', returned_on: null }],
        },
        book,
      ),
      makeEntry(
        { id: 'e3', loans: [past] },
        makeWork({ id: 'w3', type: 'book', title: 'Hyperion' }),
      ),
    ])
    const user = userEvent.setup()
    renderApp('/profile/loans')
    await user.click(await screen.findByRole('button', { name: 'Lent' }))
    const current = within(await screen.findByRole('list', { name: 'Lent now' }))
    expect(current.getByText(/To ana since/)).toBeInTheDocument()
    const returned = within(screen.getByRole('list', { name: 'Returned' }))
    expect(returned.getByText(/To a deleted account, from/)).toBeInTheDocument()
    await user.click(current.getByRole('link', { name: /Dune/ }))
    expect(await screen.findByText(/Lent to ana since/)).toBeInTheDocument()
  })
})

describe('Loan bodies', () => {
  const entry = makeEntry(
    { id: 'e1', loans: [{ id: 'l1', borrower: ana, lent_on: '2027-01-05', returned_on: null }] },
    book,
  )

  it('never returns a book before it was lent', () => {
    expect(getBackBody(entry, '2027-01-01').loans).toEqual([
      { id: 'l1', borrower: 'ana', lent_on: '2027-01-05', returned_on: '2027-01-05' },
    ])
  })

  it('adds a loan dated today to the ones already there', () => {
    expect(lendBody(entry, 'bob', '2027-01-06', 'l2').loans?.map((loan) => loan.id)).toEqual([
      'l1',
      'l2',
    ])
  })

  it('puts the latest loans first', () => {
    const other = makeEntry(
      { loans: [{ id: 'l9', borrower: ana, lent_on: '2027-01-09', returned_on: null }] },
      book,
    )
    expect(lentBooks([entry, other]).current.map(({ loan }) => loan.id)).toEqual(['l9', 'l1'])
  })
})
