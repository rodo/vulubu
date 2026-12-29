export { isbn13Of } from '../works/isbn'

/** OEU-9: independent bookshops, one line each (same list as android/core/…/Bookshops.kt). */
export const BOOKSHOPS = [
  {
    name: 'Librairies indépendantes',
    url: 'https://www.librairiesindependantes.com/product/{isbn13}/',
  },
  { name: 'Place des Libraires', url: 'https://www.placedeslibraires.fr/livre/{isbn13}' },
] as const

export function bookshopLinks(isbn13: string | null): { name: string; url: string }[] {
  if (!isbn13) return []
  return BOOKSHOPS.map((shop) => ({ name: shop.name, url: shop.url.replace('{isbn13}', isbn13) }))
}
