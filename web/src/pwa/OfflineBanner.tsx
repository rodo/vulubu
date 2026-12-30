import { useTranslation } from 'react-i18next'
import { useOnline } from '../useOnline'

/** Offline, the app shows what it keeps (my entries) and writes wait (docs/pwa.md § 7). */
export function OfflineBanner() {
  const { t } = useTranslation()
  const online = useOnline()
  if (online) return null
  return (
    <p className="banner offline-banner" role="status">
      {t('pwa.offline')}
    </p>
  )
}
