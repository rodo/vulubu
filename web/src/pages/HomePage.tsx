import { useTranslation } from 'react-i18next'
import { useMe } from '../auth/useMe'

/** Placeholder until "My entries" (#102) becomes the home page. */
export function HomePage() {
  const { t } = useTranslation()
  const me = useMe()
  return (
    <section>
      <h1>{me.data ? t('home.hello', { pseudo: me.data.pseudo }) : t('app.name')}</h1>
      <p>{t('home.comingSoon')}</p>
      <p>{t('home.androidApp')}</p>
    </section>
  )
}
