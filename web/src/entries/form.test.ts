import { makeEntry, makeWork } from '../test/fixtures'
import { newEntryValues, toWrite, validate, valuesOf } from './form'

describe('entry form rules (FIC-1 to 7)', () => {
  it('starts planned, without date, not rated, with the profile visibility', () => {
    expect(newEntryValues('followers')).toMatchObject({
      status: 'planned',
      finished_on: '',
      rating_objective: null,
      rating_personal: null,
      visibility: 'followers',
    })
  })

  it('refuses an end date in the future, and texts over their limit', () => {
    const values = { ...newEntryValues(), status: 'finished' as const, finished_on: '2026-12-30' }
    expect(validate(values, '2026-12-29')).toEqual({ finished_on: 'future' })
    expect(validate({ ...values, finished_on: '2026-12-29' }, '2026-12-29')).toEqual({})
    expect(validate({ ...newEntryValues(), quote: 'x'.repeat(501) })).toEqual({ quote: 'tooLong' })
  })

  it('sends no end date for a planned entry, and 0 as a rating', () => {
    const work = makeWork({ type: 'book' })
    const body = toWrite(
      { ...newEntryValues(), finished_on: '2026-01-01', rating_objective: 0 },
      work,
    )
    expect(body.finished_on).toBeNull()
    expect(body.rating_objective).toBe(0)
    expect(body.rating_personal).toBeNull()
  })

  it('only sends the fields of the work type', () => {
    const values = {
      ...newEntryValues(),
      book_format: 'audio' as const,
      medium: 'cinema' as const,
      language_version: 'vo' as const,
    }
    const book = toWrite(values, makeWork({ type: 'book' }))
    expect(book).toMatchObject({ book_format: 'audio' })
    expect(book).not.toHaveProperty('medium')
    const film = toWrite(values, makeWork({ type: 'film' }))
    expect(film).toMatchObject({ medium: 'cinema', language_version: 'vo' })
    expect(film).not.toHaveProperty('book_format')
    // Only films are seen at the cinema.
    expect(toWrite(values, makeWork({ type: 'series' })).medium).toBeNull()
    const video = toWrite(values, makeWork({ type: 'video' }))
    expect(video).not.toHaveProperty('medium')
  })

  it('sorts the seasons watched; none means the whole series', () => {
    const series = makeWork({ type: 'series' })
    expect(
      toWrite({ ...newEntryValues(), seasons_watched: [3, 1, 3] }, series).seasons_watched,
    ).toEqual([1, 3])
    expect(toWrite(newEntryValues(), series).seasons_watched).toBeNull()
  })

  it('keeps what the form does not edit, since PUT replaces the entry', () => {
    const entry = makeEntry({
      top_rank: 2,
      tags: ['a'],
      status: 'finished',
      finished_on: '2026-01-02',
    })
    const body = toWrite(valuesOf(entry), entry.work, entry)
    expect(body).toMatchObject({
      top_rank: 2,
      tags: ['a'],
      status: 'finished',
      finished_on: '2026-01-02',
    })
  })
})
