import { makeEntry, makeWork } from '../test/fixtures'
import { applyQuery, bookKindsOf, DEFAULT_QUERY, filterCount, tagsOf, yearsOf } from './query'

const ids = (entries: { id: string }[]) => entries.map((entry) => entry.id)

describe('My entries query (CLA-1, CLA-2)', () => {
  const novel = makeWork({
    type: 'book',
    title: 'Bel-Ami',
    people: ['Maupassant'],
    details: { kind: 'novel' },
  })
  const comic = makeWork({
    type: 'book',
    title: 'Astérix',
    people: ['Goscinny'],
    details: { kind: 'comic' },
  })
  const film = makeWork({ type: 'film', title: 'Amélie', people: [] })
  const entries = [
    makeEntry(
      {
        id: 'old',
        finished_on: '2024-05-01',
        status: 'finished',
        rating_objective: 0,
        tags: ['Polar'],
      },
      novel,
    ),
    makeEntry(
      {
        id: 'new',
        finished_on: '2026-03-01',
        status: 'finished',
        rating_objective: 4,
        rating_personal: 2,
      },
      comic,
    ),
    makeEntry(
      { id: 'planned', created_at: '2026-12-20T10:00:00Z', rating_personal: 5, tags: ['polar'] },
      film,
    ),
    makeEntry({ id: 'gone', deleted: true }, film),
  ]

  it('shows the newest first: end date, or creation day without one', () => {
    expect(ids(applyQuery(entries, DEFAULT_QUERY, 'en'))).toEqual(['planned', 'new', 'old'])
  })

  it('filters by type and status', () => {
    expect(ids(applyQuery(entries, { ...DEFAULT_QUERY, type: 'book' }, 'en'))).toEqual([
      'new',
      'old',
    ])
    expect(ids(applyQuery(entries, { ...DEFAULT_QUERY, status: 'planned' }, 'en'))).toEqual([
      'planned',
    ])
  })

  it('never counts "not rated" as 0', () => {
    // Sorted by rating: not rated after 0.
    expect(ids(applyQuery(entries, { ...DEFAULT_QUERY, sort: 'rating_objective' }, 'en'))).toEqual([
      'new',
      'old',
      'planned',
    ])
    // A minimum leaves the entries without that rating out.
    expect(ids(applyQuery(entries, { ...DEFAULT_QUERY, minPersonal: 1 }, 'en'))).toEqual([
      'planned',
      'new',
    ])
  })

  it('filters by year finished, tag (case ignored) and book form', () => {
    expect(ids(applyQuery(entries, { ...DEFAULT_QUERY, year: 2024 }, 'en'))).toEqual(['old'])
    expect(ids(applyQuery(entries, { ...DEFAULT_QUERY, tag: 'POLAR' }, 'en'))).toEqual([
      'planned',
      'old',
    ])
    expect(ids(applyQuery(entries, { ...DEFAULT_QUERY, bookKind: 'comic' }, 'en'))).toEqual(['new'])
  })

  it('sorts by title with the language rules, and by person with works without one last', () => {
    expect(ids(applyQuery(entries, { ...DEFAULT_QUERY, sort: 'title' }, 'fr'))).toEqual([
      'planned',
      'new',
      'old',
    ])
    expect(ids(applyQuery(entries, { ...DEFAULT_QUERY, sort: 'person' }, 'fr'))).toEqual([
      'new',
      'old',
      'planned',
    ])
  })

  it('lists the years, tags and forms to choose from', () => {
    expect(yearsOf(entries)).toEqual([2026, 2024])
    expect(tagsOf(entries, 'en')).toEqual(['Polar'])
    expect(bookKindsOf(entries)).toEqual(['novel', 'comic'])
  })

  it('counts the filters besides the tab and the quick status', () => {
    expect(filterCount(DEFAULT_QUERY)).toBe(0)
    expect(filterCount({ ...DEFAULT_QUERY, status: 'finished', year: 2024, minObjective: 3 })).toBe(
      2,
    )
  })
})
