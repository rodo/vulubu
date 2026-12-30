import { ARTWORK_CACHE } from './cacheNames'

/** At logout, nothing cached for one account stays for the next one (docs/pwa.md § 7).
 * The app's shell stays: it holds no personal data. */
export async function clearDataCaches(): Promise<void> {
  if (!('caches' in window)) return
  await caches.delete(ARTWORK_CACHE)
}
