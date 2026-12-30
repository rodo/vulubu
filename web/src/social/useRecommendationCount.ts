import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { useAuthStatus } from '../auth/context'
import { useApiClient, useEntriesRepository } from '../entries/context'
import { fetchRecommendationCount } from './moderation'

const FIVE_MINUTES = 5 * 60_000

/**
 * SOC-10: the number of pending recommendations, for the badge (no push notification,
 * decision 28). Read when the app opens, when it comes back to the foreground, every 5 minutes
 * while it is visible, and after my entries change: an entry on a recommended work accepts it.
 */
export function useRecommendationCount(): number {
  const client = useApiClient()
  const status = useAuthStatus()
  const repository = useEntriesRepository()
  const queries = useQueryClient()
  const count = useQuery({
    queryKey: ['recommendations', 'count'],
    queryFn: () => fetchRecommendationCount(client),
    enabled: status === 'authenticated',
    refetchInterval: FIVE_MINUTES,
    refetchOnWindowFocus: 'always',
  })

  useEffect(
    () =>
      repository.subscribe(() => {
        void queries.invalidateQueries({ queryKey: ['recommendations'] })
      }),
    [repository, queries],
  )

  return status === 'authenticated' ? (count.data ?? 0) : 0
}
