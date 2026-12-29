import type { RouteObject } from 'react-router'
import { Layout } from './Layout'
import { AboutPage } from './pages/AboutPage'
import { HomePage } from './pages/HomePage'
import { NotFoundPage } from './pages/NotFoundPage'

// The server keeps /api/, /admin/, /accounts/, /static/, /media/, /favicon.ico,
// /robots.txt, /sitemap.xml, /munin/ and the /android prefix (deploy/nginx/vulubu.nginx):
// never use them as web app routes.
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
