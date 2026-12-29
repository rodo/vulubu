import { bookshopLinks, isbn13Of } from './bookshops'

describe('independent bookshops (OEU-9)', () => {
  it('uses the ISBN-13, or converts the ISBN-10', () => {
    expect(isbn13Of('978-2-07-036024-6', null)).toBe('9782070360246')
    expect(isbn13Of(null, '2-07-036024-5')).toBe('9782070360246')
    expect(isbn13Of(null, '080442957X')).toBe('9780804429573')
  })

  it('shows nothing without a valid ISBN', () => {
    expect(isbn13Of('9782070360245', '2070360248')).toBeNull()
    expect(bookshopLinks(null)).toEqual([])
  })

  it('builds one link per bookshop', () => {
    expect(bookshopLinks('9782070360246').map((link) => link.url)).toEqual([
      'https://www.librairiesindependantes.com/product/9782070360246/',
      'https://www.placedeslibraires.fr/livre/9782070360246',
    ])
  })
})
