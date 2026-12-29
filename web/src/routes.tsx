import type { RouteObject } from 'react-router'
import { RequireAnonymous, RequireAuth } from './auth/guards'
import { Layout } from './Layout'
import { AboutPage } from './pages/AboutPage'
import { LoginPage } from './pages/auth/LoginPage'
import { PasswordResetPage } from './pages/auth/PasswordResetPage'
import { SignUpPage } from './pages/auth/SignUpPage'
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
      {
        Component: RequireAuth,
        children: [{ index: true, Component: HomePage }],
      },
      {
        Component: RequireAnonymous,
        children: [
          { path: 'login', Component: LoginPage },
          { path: 'signup', Component: SignUpPage },
        ],
      },
      // Reachable logged in too: the link is in the e-mail of a reset asked elsewhere.
      { path: 'password-reset', Component: PasswordResetPage },
      { path: 'about', Component: AboutPage },
      { path: '*', Component: NotFoundPage },
    ],
  },
]
