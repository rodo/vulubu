import { Navigate, type RouteObject } from 'react-router'
import { RequireAnonymous, RequireAuth } from './auth/guards'
import { Layout } from './Layout'
import { AboutPage } from './pages/AboutPage'
import { LoginPage } from './pages/auth/LoginPage'
import { PasswordResetPage } from './pages/auth/PasswordResetPage'
import { SignUpPage } from './pages/auth/SignUpPage'
import { EntriesPage } from './pages/entries/EntriesPage'
import { EntryDetailPage } from './pages/entries/EntryDetailPage'
import { EntryEditPage } from './pages/entries/EntryEditPage'
import { NotFoundPage } from './pages/NotFoundPage'
import { AddWorkPage } from './pages/add/AddWorkPage'
import { ManualWorkPage } from './pages/add/ManualWorkPage'
import { NewEntryPage } from './pages/add/NewEntryPage'
import { ShowFormPage } from './pages/add/ShowFormPage'
import { AddPerformancePage } from './pages/shows/AddPerformancePage'
import { ShowDetailsPage } from './pages/shows/ShowDetailsPage'
import { BookFillPage } from './pages/entries/BookFillPage'
import { FeedPage } from './pages/social/FeedPage'
import { PeopleListPage } from './pages/profile/PeopleListPage'
import { FriendRequestsPage } from './pages/profile/FriendRequestsPage'
import { LoansPage } from './pages/profile/LoansPage'
import { ProfilePage } from './pages/profile/ProfilePage'
import { InboxPage } from './pages/social/InboxPage'
import { RecommendPage } from './pages/social/RecommendPage'
import { PeoplePage } from './pages/social/PeoplePage'
import { SharedEntryPage } from './pages/social/SharedEntryPage'
import { UserPage } from './pages/social/UserPage'
import { WorkPage } from './pages/social/WorkPage'

// The server keeps /api/, /admin/, /accounts/, /s/, /static/, /media/, /favicon.ico,
// /robots.txt, /sitemap.xml, /munin/ and the /android prefix (docs/web-hosting.md § 4.2):
// never use them as web app routes.
export const routes: RouteObject[] = [
  {
    path: '/',
    Component: Layout,
    children: [
      {
        Component: RequireAuth,
        children: [
          { index: true, Component: EntriesPage },
          { path: 'entries/:id', Component: EntryDetailPage },
          { path: 'entries/:id/edit', Component: EntryEditPage },
          { path: 'entries/:id/book', Component: BookFillPage },
          { path: 'entries/new', Component: NewEntryPage },
          { path: 'add', Component: AddWorkPage },
          { path: 'add/manual', Component: ManualWorkPage },
          { path: 'add/show', Component: ShowFormPage },
          { path: 'feed', Component: FeedPage },
          { path: 'people', Component: PeoplePage },
          { path: 'users/:pseudo', Component: UserPage },
          { path: 'works/:id', Component: WorkPage },
          { path: 'works/:id/recommend', Component: RecommendPage },
          { path: 'works/:id/performances/new', Component: AddPerformancePage },
          { path: 'works/:id/show-details', Component: ShowDetailsPage },
          { path: 'inbox', Component: InboxPage },
          { path: 'profile', Component: ProfilePage },
          { path: 'profile/friends', element: <PeopleListPage list="friends" /> },
          { path: 'profile/friend-requests', Component: FriendRequestsPage },
          { path: 'profile/following', element: <PeopleListPage list="following" /> },
          { path: 'profile/followers', element: <PeopleListPage list="followers" /> },
          { path: 'profile/blocked', element: <PeopleListPage list="blocked" /> },
          { path: 'profile/loans', Component: LoansPage },
          // The former addresses of the two lists, before they became tabs.
          {
            path: 'profile/lent-books',
            element: <Navigate to="/profile/loans?tab=lent" replace />,
          },
          { path: 'profile/borrowed-books', element: <Navigate to="/profile/loans" replace /> },
          { path: 'shared/:id', Component: SharedEntryPage },
        ],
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
