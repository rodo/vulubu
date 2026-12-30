import { useInfiniteQuery, type QueryKey } from '@tanstack/react-query'
import type { SharedEntryPage } from './api'

/** A cursor-paginated list of shared entries (`next` is the cursor of the next page). */
export function usePagedEntries(
  key: QueryKey,
  fetchPage: (cursor: string | null) => Promise<SharedEntryPage>,
  enabled = true,
) {
  return useInfiniteQuery({
    queryKey: key,
    queryFn: ({ pageParam }) => fetchPage(pageParam),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.next,
    enabled,
  })
}
