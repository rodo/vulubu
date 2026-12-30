import { makeEntry, makeWork } from '../test/fixtures'
import {
  ALL_TYPES,
  applyQuery,
  bookKindsOf,
  DEFAULT_QUERY,
  filterCount,
  loadTypes,
  onlyType,
  saveTypes,
  singleType,
  tagsOf,
  toggleType,
  yearsOf,
} from './query'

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
    expect(ids(applyQuery(entries, { ...DEFAULT_QUERY, types: ['book'] }, 'en'))).toEqual([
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

describe('type buttons (issue #96)', () => {
  it('toggles a type but never releases the last pressed one', () => {
    const films = { ...DEFAULT_QUERY, types: ['film' as const] }
    expect(toggleType(films, 'book').types).toEqual(['book', 'film'])
    expect(toggleType(toggleType(films, 'book'), 'book').types).toEqual(['film'])
    expect(toggleType(films, 'film')).toBe(films)
    expect(singleType(films)).toBe('film')
    expect(singleType(DEFAULT_QUERY)).toBeNull()
  })

  it('keeps a type alone on a long press, then presses them all again', () => {
    const alone = onlyType(DEFAULT_QUERY, 'series')
    expect(alone.types).toEqual(['series'])
    expect(onlyType(alone, 'series').types).toEqual(ALL_TYPES)
  })

  it('drops the form filter when Books is released', () => {
    const novels = { ...DEFAULT_QUERY, bookKind: 'novel' as const }
    expect(toggleType(novels, 'film').bookKind).toBe('novel')
    expect(toggleType(novels, 'book').bookKind).toBeNull()
    expect(onlyType(novels, 'video').bookKind).toBeNull()
  })

  it('stores the pressed types, all of them the first time or when unreadable', () => {
    localStorage.clear()
    expect(loadTypes()).toEqual(ALL_TYPES)
    saveTypes(['video', 'book'])
    expect(loadTypes()).toEqual(['book', 'video'])
    localStorage.setItem('vulubu.entryTypes', 'nonsense')
    expect(loadTypes()).toEqual(ALL_TYPES)
  })
})
