import { isbn13Of, toIsbn13 } from './isbn'

describe('toIsbn13 (OEU-2)', () => {
  it('accepts an ISBN-13 with spaces or hyphens', () => {
    expect(toIsbn13('978-2-07-036024-6')).toBe('9782070360246')
    expect(toIsbn13(' 979 10 2222222 8 ')).toBe('9791022222228')
  })

  it('converts an ISBN-10, X check digit included', () => {
    expect(toIsbn13('2-07-036024-5')).toBe('9782070360246')
    expect(toIsbn13('080442957x')).toBe('9780804429573')
  })

  it('refuses a wrong check digit, a wrong length or a non-book EAN', () => {
    expect(toIsbn13('9782070360247')).toBeNull()
    expect(toIsbn13('2070360246')).toBeNull()
    expect(toIsbn13('97820703602')).toBeNull()
    expect(toIsbn13('4006381333931')).toBeNull() // a valid EAN-13, not a book
    expect(toIsbn13('')).toBeNull()
  })

  it('keeps isbn13Of for the bookshops', () => {
    expect(isbn13Of(null, '2070360245')).toBe('9782070360246')
  })
})
