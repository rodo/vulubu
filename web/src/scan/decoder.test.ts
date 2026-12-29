import * as zxing from 'zxing-wasm/reader'
import wasm from 'zxing-wasm/reader/zxing_reader.wasm?inline'
import book from './fixtures/book-9782070360246.png?inline'
import photo from './fixtures/book-photo-9782070360246.png?inline'
import blank from './fixtures/no-barcode.png?inline'
import product from './fixtures/not-a-book-4006381333931.png?inline'
import { isbnFromBarcode } from './barcode'
import { decodeEan13 } from './decoder'

/** The bytes of a data URL (Vite's `?inline`): no file access, no CDN. */
function bytes(dataUrl: string): Uint8Array<ArrayBuffer> {
  const binary = atob(dataUrl.slice(dataUrl.indexOf(',') + 1))
  return Uint8Array.from(binary, (char) => char.charCodeAt(0))
}

// In the tests the .wasm is given as bytes; the web app serves it as one of its assets.
async function load() {
  await zxing.prepareZXingModule({
    overrides: { wasmBinary: bytes(wasm).buffer },
    fireImmediately: true,
  })
  return zxing
}

const IMAGES: Record<string, string> = {
  'book-9782070360246': book,
  'book-photo-9782070360246': photo,
  'not-a-book-4006381333931': product,
  'no-barcode': blank,
}

const decode = (name: string) => decodeEan13(bytes(IMAGES[name]!), load)

describe('barcode images (OEU-3)', () => {
  it('reads the ISBN of a book', async () => {
    const text = await decode('book-9782070360246')
    expect(isbnFromBarcode(text!)).toBe('9782070360246')
  })

  it('reads it from a photo: tilted, blurred, noisy, on a page', async () => {
    expect(await decode('book-photo-9782070360246')).toBe('9782070360246')
  })

  it('reads a product code, which is not a book', async () => {
    const text = await decode('not-a-book-4006381333931')
    expect(text).toBe('4006381333931')
    expect(isbnFromBarcode(text!)).toBeNull()
  })

  it('finds nothing in an image without a barcode', async () => {
    expect(await decode('no-barcode')).toBeNull()
  })
})
