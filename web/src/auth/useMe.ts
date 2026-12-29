import { useQuery } from '@tanstack/react-query'
import { api, unwrap } from '../api/client'

/** My profile (`GET me/`). */
export function useMe() {
  return useQuery({
    queryKey: ['me'],
    queryFn: async () => unwrap(await api.GET('/me/')),
  })
}
