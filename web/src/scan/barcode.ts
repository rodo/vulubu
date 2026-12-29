import { toIsbn13 } from '../works/isbn'

/**
 * OEU-3, rules 3 and 4 (as android/core/…/Isbn.fromBarcode): an EAN-13 is a book code if it
 * starts with 978 or 979 and its check digit is valid; it is then the ISBN-13. A 5-digit
 * add-on (the price), if read next to it, is ignored.
 */
export function isbnFromBarcode(text: string): string | null {
  const digits = text.replace(/\D/g, '').slice(0, 13)
  if (!/^97[89]\d{10}$/.test(digits)) return null
  return toIsbn13(digits)
}
