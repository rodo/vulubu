import { useQuery } from '@tanstack/react-query'
import { useAuthStatus } from '../auth/context'
import { useApiClient } from '../entries/context'
import { fetchFriendRequestCount } from './friends'

const FIVE_MINUTES = 5 * 60_000

/**
 * SOC-11: the number of friend requests waiting for my answer, for the badge on "Profile" (no
 * push notification, decision 28). Read like the recommendations badge: when the app opens,
 * when it comes back to the foreground and every 5 minutes while it is visible; my own answers
 * invalidate it.
 */
export function useFriendRequestCount(): number {
  const client = useApiClient()
  const status = useAuthStatus()
  const count = useQuery({
    queryKey: ['friend-requests', 'count'],
    queryFn: () => fetchFriendRequestCount(client),
    enabled: status === 'authenticated',
    refetchInterval: FIVE_MINUTES,
    refetchOnWindowFocus: 'always',
  })
  return status === 'authenticated' ? (count.data ?? 0) : 0
}
