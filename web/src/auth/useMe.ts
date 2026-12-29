import { useQuery } from '@tanstack/react-query'
import { unwrap } from '../api/client'
import { useApiClient } from '../entries/context'

/** My profile (`GET me/`). */
export function useMe() {
  const api = useApiClient()
  return useQuery({
    queryKey: ['me'],
    queryFn: async () => unwrap(await api.GET('/me/')),
  })
}
