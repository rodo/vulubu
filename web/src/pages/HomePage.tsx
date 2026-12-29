import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { api, unwrap } from '../api/client'

export function HomePage() {
  const { t } = useTranslation()
  const health = useQuery({
    queryKey: ['health'],
    queryFn: async () => unwrap(await api.GET('/health/')),
  })
  const status = health.isPending ? 'checking' : health.isSuccess ? 'ok' : 'error'

  return (
    <section>
      <h1>{t('app.name')}</h1>
      <p>{t('app.tagline')}</p>
      <p>{t('home.comingSoon')}</p>
      <p>{t('home.androidApp')}</p>
      <p className="status" data-status={status} role="status">
        {t('home.api.status', { state: t(`home.api.${status}`) })}
      </p>
    </section>
  )
}
