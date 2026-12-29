// Build-time configuration (docs/pwa.md § 3): never hard-code the domain.

function withoutTrailingSlash(url: string): string {
  return url.replace(/\/+$/, '')
}

export const API_BASE_URL = withoutTrailingSlash(import.meta.env.VITE_API_BASE_URL || '/api/v1')

export const GOOGLE_CLIENT_ID = import.meta.env.VITE_GOOGLE_CLIENT_ID || null

export const APP_VERSION = __APP_VERSION__
export const APP_COMMIT = __APP_COMMIT__
