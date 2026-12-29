import type { RouteObject } from 'react-router'
import { Layout } from './Layout'
import { AboutPage } from './pages/AboutPage'
import { HomePage } from './pages/HomePage'
import { NotFoundPage } from './pages/NotFoundPage'

// The server keeps /api/, /admin/, /accounts/, /static/ and /media/:
// never use them as web app routes (docs/pwa.md § 3).
export const routes: RouteObject[] = [
  {
    path: '/',
    Component: Layout,
    children: [
      { index: true, Component: HomePage },
      { path: 'about', Component: AboutPage },
      { path: '*', Component: NotFoundPage },
    ],
  },
]
