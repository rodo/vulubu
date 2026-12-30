import { useQuery } from '@tanstack/react-query'
import { unwrap } from '../api/client'
import { useApiClient } from '../entries/context'

/** My profile (`GET me/`); `enabled: false` while nobody is logged in. */
export function useMe(enabled = true) {
  const api = useApiClient()
  return useQuery({
    queryKey: ['me'],
    queryFn: async () => unwrap(await api.GET('/me/')),
    enabled,
  })
}
