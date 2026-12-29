/** OEU-9: independent bookshops, one line each (same list as android/core/…/Bookshops.kt). */
export const BOOKSHOPS = [
  {
    name: 'Librairies indépendantes',
    url: 'https://www.librairiesindependantes.com/product/{isbn13}/',
  },
  { name: 'Place des Libraires', url: 'https://www.placedeslibraires.fr/livre/{isbn13}' },
] as const

function digits(isbn: string | null | undefined): string {
  return (isbn ?? '').replace(/[\s-]/g, '').toUpperCase()
}

function validIsbn13(isbn: string): boolean {
  if (!/^97[89]\d{10}$/.test(isbn)) return false
  const sum = [...isbn].reduce((total, digit, i) => total + Number(digit) * (i % 2 ? 3 : 1), 0)
  return sum % 10 === 0
}

function isbn10To13(isbn: string): string | null {
  if (!/^\d{9}[\dX]$/.test(isbn)) return null
  const sum = [...isbn].reduce((total, c, i) => total + (c === 'X' ? 10 : Number(c)) * (10 - i), 0)
  if (sum % 11 !== 0) return null
  const body = `978${isbn.slice(0, 9)}`
  const check = (10 - ([...body].reduce((t, d, i) => t + Number(d) * (i % 2 ? 3 : 1), 0) % 10)) % 10
  return body + check
}

/** The ISBN-13 of a book, from its ISBN-13 or its ISBN-10; null without a valid one. */
export function isbn13Of(isbn13?: string | null, isbn10?: string | null): string | null {
  const thirteen = digits(isbn13)
  if (validIsbn13(thirteen)) return thirteen
  return isbn10To13(digits(isbn10))
}

export function bookshopLinks(isbn13: string | null): { name: string; url: string }[] {
  if (!isbn13) return []
  return BOOKSHOPS.map((shop) => ({ name: shop.name, url: shop.url.replace('{isbn13}', isbn13) }))
}
