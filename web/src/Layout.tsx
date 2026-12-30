import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { NavLink, Outlet } from 'react-router'
import { useAuthStatus, useSession } from './auth/context'
import { Badge } from './social/Badge'
import { useRecommendationCount } from './social/useRecommendationCount'

export function Layout() {
  const { t } = useTranslation()
  const status = useAuthStatus()
  const session = useSession()
  const [leaving, setLeaving] = useState(false)
  const pending = useRecommendationCount()

  async function signOut() {
    setLeaving(true)
    try {
      await session.signOut() // RequireAuth then shows the login page
    } finally {
      setLeaving(false)
    }
  }

  return (
    <div className="layout">
      <header className="header">
        <span className="brand">{t('app.name')}</span>
        <nav aria-label={t('nav.label')}>
          {status === 'authenticated' && (
            <>
              <NavLink to="/" end>
                {t('nav.entries')}
              </NavLink>
              <NavLink to="/add">{t('nav.add')}</NavLink>
              <NavLink to="/feed">
                {t('nav.feed')}
                <Badge count={pending} />
              </NavLink>
            </>
          )}
          <NavLink to="/about">{t('nav.about')}</NavLink>
          {status === 'authenticated' && (
            <button type="button" className="link" onClick={signOut} disabled={leaving}>
              {t('nav.signOut')}
            </button>
          )}
        </nav>
      </header>
      <main className="content">
        <Outlet />
      </main>
    </div>
  )
}
