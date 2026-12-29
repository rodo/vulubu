import { useTranslation } from 'react-i18next'
import { NavLink, Outlet } from 'react-router'

export function Layout() {
  const { t } = useTranslation()
  return (
    <div className="layout">
      <header className="header">
        <span className="brand">{t('app.name')}</span>
        <nav aria-label={t('app.name')}>
          <NavLink to="/" end>
            {t('nav.home')}
          </NavLink>
          <NavLink to="/about">{t('nav.about')}</NavLink>
        </nav>
      </header>
      <main className="content">
        <Outlet />
      </main>
    </div>
  )
}
