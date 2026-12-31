import { useTranslation } from 'react-i18next'
import { NavLink, Outlet } from 'react-router'
import { useAuthStatus } from './auth/context'
import { useMe } from './auth/useMe'
import { WorkTypesCarousel } from './onboarding/WorkTypesCarousel'
import { useAccountLanguage } from './profile/useAccountLanguage'
import { InstallBanner } from './pwa/InstallBanner'
import { OfflineBanner } from './pwa/OfflineBanner'
import { UpdateBanner } from './pwa/UpdateBanner'
import { Badge } from './social/Badge'
import { useFriendRequestCount } from './social/useFriendRequestCount'
import { useRecommendationCount } from './social/useRecommendationCount'

export function Layout() {
  const { t } = useTranslation()
  const status = useAuthStatus()
  const pending = useRecommendationCount()
  const friendRequests = useFriendRequestCount()
  const me = useMe(status === 'authenticated')
  // Issue #146: until I choose my kinds of works, the carousel takes the place of the page.
  const choosing = status === 'authenticated' && me.data?.work_types === null
  useAccountLanguage()

  return (
    <div className="layout">
      <header className="header">
        <span className="brand">{t('app.name')}</span>
        <nav aria-label={t('nav.label')}>
          {status === 'authenticated' ? (
            <>
              <NavLink to="/" end>
                {t('nav.entries')}
              </NavLink>
              <NavLink to="/add">{t('nav.add')}</NavLink>
              <NavLink to="/feed">
                {t('nav.feed')}
                <Badge count={pending} />
              </NavLink>
              {/* Log out and About are at the bottom of the profile, as on Android. */}
              <NavLink to="/profile">
                {t('nav.profile')}
                {/* SOC-11: friend requests waiting, answered from my profile (screen 16). */}
                <Badge count={friendRequests} label="friendRequests" />
              </NavLink>
            </>
          ) : (
            <NavLink to="/about">{t('nav.about')}</NavLink>
          )}
        </nav>
      </header>
      <OfflineBanner />
      <UpdateBanner />
      <InstallBanner />
      <main className="content">{choosing ? <WorkTypesCarousel /> : <Outlet />}</main>
    </div>
  )
}
