import { useTranslation } from 'react-i18next'
import { APP_COMMIT, APP_VERSION } from '../config'

export function AboutPage() {
  const { t } = useTranslation()
  return (
    <section>
      <h1>{t('about.title')}</h1>
      <p>{t('about.version', { version: APP_VERSION, commit: APP_COMMIT })}</p>
    </section>
  )
}
