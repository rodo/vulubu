import {
  emptyManual,
  manualFieldOf,
  manualServerErrors,
  toManualBody,
  validateManual,
} from './manual'

describe('manual work (OEU-4)', () => {
  it('requires a title and checks the year, the ISBN and the number', () => {
    expect(validateManual('book', emptyManual())).toEqual({ title: 'required' })
    const errors = validateManual(
      'book',
      emptyManual({ title: 'X', year: '999', isbn: '123', number: '0' }),
      2026,
    )
    expect(errors).toEqual({ year: 'year', isbn: 'isbn', number: 'number' })
    expect(validateManual('film', emptyManual({ title: 'X', year: '2031' }), 2026)).toEqual({})
    expect(validateManual('film', emptyManual({ title: 'X', year: '2032' }), 2026)).toEqual({
      year: 'year',
    })
    expect(validateManual('book', emptyManual({ title: 'x'.repeat(501) }))).toEqual({
      title: 'tooLong',
    })
  })

  it('builds the body of a book with the fields of its type only', () => {
    const body = toManualBody(
      'book',
      emptyManual({
        title: '  Les Misérables ',
        original_title: 'Les Misérables',
        year: '1862',
        people: 'Victor Hugo, ,  ',
        isbn: '2-07-036024-5',
        publisher: ' Gallimard ',
        collection: '',
        kind: 'novel',
        number: '1900',
      }),
    )
    expect(body).toEqual({
      type: 'book',
      title: 'Les Misérables',
      year: 1862,
      details: {
        authors: ['Victor Hugo'],
        isbn13: '9782070360246',
        publisher: 'Gallimard',
        kind: 'novel',
        page_count: 1900,
      },
    })
  })

  it('puts the people and the number in the fields of a film or a series', () => {
    expect(
      toManualBody('film', emptyManual({ title: 'M', people: 'Fritz Lang', number: '117' })),
    ).toEqual({
      type: 'film',
      title: 'M',
      details: { directors: ['Fritz Lang'], runtime_minutes: 117 },
    })
    expect(
      toManualBody(
        'series',
        emptyManual({ title: 'T', people: 'David Lynch', number: '3', isbn: '2070360245' }),
      ),
    ).toEqual({
      type: 'series',
      title: 'T',
      details: { creators: ['David Lynch'], season_count: 3 },
    })
  })

  it('flattens the errors of details and maps them to the form', () => {
    const errors = manualServerErrors({
      title: ['Too long.'],
      details: { isbn13: ['Invalid ISBN.'], page_count: ['Too big.'] },
    })
    expect(errors).toEqual({ title: 'Too long.', isbn13: 'Invalid ISBN.', page_count: 'Too big.' })
    expect(manualFieldOf('book', 'isbn13')).toBe('isbn')
    expect(manualFieldOf('book', 'page_count')).toBe('number')
    expect(manualFieldOf('film', 'directors')).toBe('people')
    expect(manualFieldOf('film', 'something')).toBeNull()
  })
})
