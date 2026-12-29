/// <reference types="vitest/config" />
import { execSync } from 'node:child_process'
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import pkg from './package.json' with { type: 'json' }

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

export default defineConfig({
  plugins: [react()],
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
