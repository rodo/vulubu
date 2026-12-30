import { useTranslation } from 'react-i18next'
import { useRegisterSW } from 'virtual:pwa-register/react'

/** Registers the service worker; when a deployment brings a new version, offers to
 * reload. Never reloads by itself: a form being filled in would be lost
 * (docs/pwa.md § 8). */
export function UpdateBanner() {
  const { t } = useTranslation()
  const {
    needRefresh: [needRefresh, setNeedRefresh],
    updateServiceWorker,
  } = useRegisterSW({
    // A tab left open for days still sees new versions.
    onRegisteredSW(_url, registration) {
      if (registration) setInterval(() => void registration.update(), 60 * 60 * 1000)
    },
  })

  if (!needRefresh) return null
  return (
    <aside className="banner" role="status" aria-label={t('pwa.update.label')}>
      <p>{t('pwa.update.text')}</p>
      <button type="button" className="primary" onClick={() => void updateServiceWorker(true)}>
        {t('pwa.update.reload')}
      </button>
      <button type="button" className="link" onClick={() => setNeedRefresh(false)}>
        {t('pwa.update.later')}
      </button>
    </aside>
  )
}
