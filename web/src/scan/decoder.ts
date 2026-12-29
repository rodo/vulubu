import type { ReaderOptions } from 'zxing-wasm/reader'

type Reader = typeof import('zxing-wasm/reader')

/** An image file (PNG, JPEG…) or the pixels of a video frame. */
export type ScanImage = Blob | ArrayBuffer | Uint8Array | ImageData

/** EAN-13 only (OEU-3, rule 2): faster, and nothing else is a book. Add-ons are ignored. */
const OPTIONS: ReaderOptions = {
  formats: ['EAN13'],
  tryHarder: true,
  maxNumberOfSymbols: 1,
  eanAddOnSymbol: 'Ignore',
}

let reader: Promise<Reader> | null = null

/**
 * The decoder, loaded on the first scan only (about 1 MB of WebAssembly). The .wasm file is
 * one of the web app's own assets: never fetched from a CDN (the CSP allows 'self' only).
 */
export function loadReader(): Promise<Reader> {
  reader ??= Promise.all([
    import('zxing-wasm/reader'),
    import('zxing-wasm/reader/zxing_reader.wasm?url'),
  ])
    .then(async ([module, { default: wasmUrl }]) => {
      await module.prepareZXingModule({
        overrides: {
          locateFile: (path: string, prefix: string) =>
            path.endsWith('.wasm') ? wasmUrl : prefix + path,
        },
        fireImmediately: true,
      })
      return module
    })
    .catch((error: unknown) => {
      reader = null // a network failure: try again on the next scan
      throw error
    })
  return reader
}

/** The text of the first valid EAN-13 found in the image, or null (decoded on the device). */
export async function decodeEan13(
  image: ScanImage,
  load: () => Promise<Reader> = loadReader,
): Promise<string | null> {
  const { readBarcodes } = await load()
  const results = await readBarcodes(image, OPTIONS)
  return results.find((result) => result.isValid)?.text ?? null
}
