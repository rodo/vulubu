import { isbnFromBarcode } from './barcode'

describe('isbnFromBarcode (OEU-3, rules 3 and 4)', () => {
  it('accepts an EAN-13 starting with 978 or 979 with a valid check digit', () => {
    expect(isbnFromBarcode('9782070360246')).toBe('9782070360246')
    expect(isbnFromBarcode('9791022222228')).toBe('9791022222228')
  })

  it('ignores the 5-digit add-on printed next to it', () => {
    expect(isbnFromBarcode('9782070360246 51299')).toBe('9782070360246')
  })

  it('refuses another product, a wrong check digit or a short code', () => {
    expect(isbnFromBarcode('4006381333931')).toBeNull()
    expect(isbnFromBarcode('9782070360247')).toBeNull()
    expect(isbnFromBarcode('978207036024')).toBeNull()
  })
})
