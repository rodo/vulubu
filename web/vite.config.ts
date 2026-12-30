/// <reference types="vitest/config" />
import { execSync } from 'node:child_process'
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import { VitePWA } from 'vite-plugin-pwa'
import pkg from './package.json' with { type: 'json' }
import { ARTWORK_CACHE } from './src/pwa/cacheNames.ts'

// Commit shown in "About" (docs/pwa.md § 8); CI may pass it explicitly.
function commit(): string {
  if (process.env.VULUBU_WEB_COMMIT) return process.env.VULUBU_WEB_COMMIT
  try {
    return execSync('git rev-parse --short HEAD').toString().trim()
  } catch {
    return 'unknown'
  }
}

// Django runs on :8000 in development. Proxying /api/ and /media/ keeps the
// web app and the API on the same origin, as in production (no CORS).
const backend = process.env.VULUBU_BACKEND ?? 'http://localhost:8000'

// Paths the Django server answers on the same domain: the service worker must
// never answer them with the web app's index.html.
const SERVER_PATHS = [
  /^\/api\//,
  /^\/media\//,
  /^\/static\//,
  /^\/accounts\//,
  /^\/admin\//,
  /^\/s\//, // public share pages (issue #126)
  /^\/android/,
  /^\/munin\//,
  /^\/robots\.txt$/,
  /^\/sitemap\.xml$/,
]

export default defineConfig({
  plugins: [
    react(),
    // Installation and offline shell (docs/pwa.md § 7, § 8).
    VitePWA({
      // A new version waits for "Reload" (src/pwa/UpdateBanner.tsx), never forced.
      registerType: 'prompt',
      injectRegister: false,
      includeAssets: ['favicon.svg', 'apple-touch-icon-180x180.png'],
      manifest: {
        name: 'vulubu',
        short_name: 'vulubu',
        description: 'Books, films and series to read or watch, rated and shared.',
        lang: 'en',
        start_url: '/',
        scope: '/',
        display: 'standalone',
        theme_color: '#3b5bdb',
        background_color: '#ffffff',
        icons: [
          { src: '/pwa-192x192.png', sizes: '192x192', type: 'image/png' },
          { src: '/pwa-512x512.png', sizes: '512x512', type: 'image/png', purpose: 'any' },
          {
            src: '/maskable-icon-512x512.png',
            sizes: '512x512',
            type: 'image/png',
            purpose: 'maskable',
          },
        ],
      },
      workbox: {
        // The shell: the app opens without a network. The barcode decoder
        // (.wasm, 1 MB) stays out: it loads when scanning, online.
        globPatterns: ['**/*.{js,css,html,svg,png}'],
        globIgnores: ['**/zxing_reader-*'],
        maximumFileSizeToCacheInBytes: 3 * 1024 * 1024,
        // One sw.js, no workbox-*.js beside it: nginx revalidates sw.js only.
        inlineWorkboxRuntime: true,
        navigateFallback: '/index.html',
        navigateFallbackDenylist: SERVER_PATHS,
        cleanupOutdatedCaches: true,
        // The API is never cached by the service worker: my entries are kept in
        // IndexedDB (src/entries/db.ts). Artwork is: bounded, oldest purged,
        // emptied at logout (src/pwa/caches.ts).
        runtimeCaching: [
          {
            urlPattern: ({ request, url }) =>
              request.destination === 'image' && !url.pathname.startsWith('/api/'),
            handler: 'CacheFirst',
            options: {
              cacheName: ARTWORK_CACHE,
              expiration: {
                maxEntries: 400,
                maxAgeSeconds: 60 * 60 * 24 * 60,
                purgeOnQuotaError: true,
              },
              // 0: covers from other sites (opaque answers).
              cacheableResponse: { statuses: [0, 200] },
            },
          },
        ],
      },
    }),
  ],
  // Tests read the barcode decoder's .wasm with `?inline` (src/scan/decoder.test.ts).
  assetsInclude: process.env.VITEST ? ['**/*.wasm'] : [],
  define: {
    __APP_VERSION__: JSON.stringify(pkg.version),
    __APP_COMMIT__: JSON.stringify(commit()),
  },
  server: {
    proxy: {
      '/api/': backend,
      '/media/': backend,
      '/s/': backend,
    },
  },
  test: {
    globals: true,
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    include: ['src/**/*.test.{ts,tsx}'],
    // Node's fetch needs an absolute URL; MSW answers on this origin.
    env: { VITE_API_BASE_URL: 'http://localhost/api/v1', VITE_GOOGLE_CLIENT_ID: 'test-client-id' },
  },
})
