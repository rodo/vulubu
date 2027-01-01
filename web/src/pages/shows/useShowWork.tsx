import { useQuery, useQueryClient } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useLocation } from 'react-router'
import { ApiError } from '../../api/client'
import { useApiClient, useEntriesRepository } from '../../entries/context'
import { errorMessage } from '../../errors'
import { fetchWorkDetail, type WorkDetail } from '../../social/api'

/**
 * The show a page of OEU-18 works on (online only): its page as the API gives it, or what to
 * show while it loads or cannot. [done]: the work changed on the server, read again everywhere.
 */
export function useShowWork(id: string): {
  work: WorkDetail | undefined
  fallback: ReactNode
  back: string
  done: () => Promise<void>
} {
  const { t } = useTranslation()
  const client = useApiClient()
  const repository = useEntriesRepository()
  const queries = useQueryClient()
  const location = useLocation()
  const back = (location.state as { from?: string } | null)?.from ?? `/works/${id}`
  const query = useQuery({
    queryKey: ['work-detail', id],
    queryFn: () => fetchWorkDetail(client, id),
    retry: (count, error) => !(error instanceof ApiError && error.status === 404) && count < 2,
  })

  async function done() {
    const work = await fetchWorkDetail(client, id)
    queries.setQueryData(['work-detail', id], work)
    await repository.updateWork(work)
  }

  let fallback: ReactNode = null
  if (query.isPending) fallback = <p role="status">{t('common.loading')}</p>
  else if (query.isError || query.data.type !== 'show') {
    const missing =
      !query.isError || (query.error instanceof ApiError && query.error.status === 404)
    fallback = (
      <section>
        <h1>{missing ? t('social.work.notFound') : errorMessage(query.error, t)}</h1>
        <Link to="/">{t('entry.backToList')}</Link>
      </section>
    )
  }
  return { work: fallback ? undefined : query.data, fallback, back, done }
}
