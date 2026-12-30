/// <reference types="vite/client" />
/// <reference types="vite-plugin-pwa/react" />

interface ImportMetaEnv {
  /** API base URL, relative by default (same origin as the web app). */
  readonly VITE_API_BASE_URL?: string
  /** Google OAuth Web client ID; Google sign-in is hidden without it. */
  readonly VITE_GOOGLE_CLIENT_ID?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}

declare const __APP_VERSION__: string
declare const __APP_COMMIT__: string
