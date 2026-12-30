import type { InfiniteData, UseInfiniteQueryResult } from '@tanstack/react-query'
import { useEffect, useRef, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { errorMessage } from '../errors'

/**
 * A list read page by page with a cursor: the next page loads when the end of the list comes
 * into view, or with the "Load more" button (keyboard, no IntersectionObserver).
 */
export function PagedList<T extends { id: string }>({
  query,
  render,
  empty,
  label,
}: {
  query: UseInfiniteQueryResult<InfiniteData<{ results: T[]; next: string | null }>>
  render: (item: T) => ReactNode
  empty: ReactNode
  label: string
}) {
  const { t } = useTranslation()
  const sentinel = useRef<HTMLDivElement>(null)
  const { data, hasNextPage, isFetchingNextPage, fetchNextPage } = query

  useEffect(() => {
    const element = sentinel.current
    if (!element || !hasNextPage || typeof IntersectionObserver === 'undefined') return
    const observer = new IntersectionObserver(
      (seen) => {
        if (seen.some((entry) => entry.isIntersecting) && !isFetchingNextPage) {
          void fetchNextPage()
        }
      },
      { rootMargin: '400px' },
    )
    observer.observe(element)
    return () => observer.disconnect()
  }, [hasNextPage, isFetchingNextPage, fetchNextPage])

  if (query.isPending) return <p role="status">{t('common.loading')}</p>
  if (query.isError && !data) {
    return (
      <div className="banner" role="alert">
        <p>{errorMessage(query.error, t)}</p>
        <button type="button" className="link" onClick={() => void query.refetch()}>
          {t('common.retry')}
        </button>
      </div>
    )
  }
  const items = data?.pages.flatMap((page) => page.results) ?? []
  if (items.length === 0) return <div className="empty">{empty}</div>
  return (
    <>
      <ul className="shared-list" aria-label={label}>
        {items.map((item) => (
          <li key={item.id}>{render(item)}</li>
        ))}
      </ul>
      {query.isFetchNextPageError && (
        <p className="form-error" role="alert">
          {errorMessage(query.error, t)}
        </p>
      )}
      {hasNextPage && (
        <div ref={sentinel} className="load-more">
          <button
            type="button"
            className="outline"
            onClick={() => void fetchNextPage()}
            disabled={isFetchingNextPage}
          >
            {isFetchingNextPage ? t('common.loading') : t('social.loadMore')}
          </button>
        </div>
      )}
    </>
  )
}
