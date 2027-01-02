import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Link, useParams } from 'react-router'
import { ApiError } from '../../api/client'
import { useApiClient } from '../../entries/context'
import { seenOnText } from '../../entries/labels'
import { errorMessage } from '../../errors'
import { fetchSharedEntry } from '../../social/api'
import { useMe } from '../../auth/useMe'
import { ReportButton } from '../../social/ReportForm'
import { ShareButton } from '../../social/ShareButton'
import { SharedEntryCard } from '../../social/SharedEntryCard'
import { ShowBlock } from '../../shows/ShowBlock'

/**
 * Screen 11: someone's entry, opened from a list or a shared link. A hidden or deleted entry
 * gives the same 404 as a missing one, and the same message.
 */
export function SharedEntryPage() {
  const { id = '' } = useParams()
  const { t } = useTranslation()
  const client = useApiClient()
  const me = useMe()
  const entry = useQuery({
    queryKey: ['shared-entry', id],
    queryFn: () => fetchSharedEntry(client, id),
    retry: (count, error) => !(error instanceof ApiError && error.status === 404) && count < 2,
  })
  if (entry.isPending) return <p role="status">{t('common.loading')}</p>
  if (entry.isError) {
    const missing = entry.error instanceof ApiError && entry.error.status === 404
    return (
      <section>
        <h1>{missing ? t('social.shared.notFound') : errorMessage(entry.error, t)}</h1>
        <Link to="/feed">{t('social.feed.title')}</Link>
      </section>
    )
  }
  const { work, author } = entry.data
  const seenOn = seenOnText(entry.data, t)
  return (
    <section className="shared-page">
      <h1>{t('social.shared.title', { pseudo: author.pseudo, title: work.title })}</h1>
      <SharedEntryCard entry={entry.data} />
      {/* Issue #139: where the author watched it ("Streaming · Netflix"). */}
      {seenOn && <p className="hint">{t('viewings.seenOn', { value: seenOn })}</p>}
      {/* Screen 11: the show and the performance seen, no action. */}
      <ShowBlock work={work} seen={entry.data.performance_id} />
      <p className="inline">
        <Link to={`/works/${work.id}`}>{t('social.work.open')}</Link>
        <ShareButton path={`/shared/${entry.data.id}`} title={work.title} />
      </p>
      {/* SOC-8, decision 25: an entry is reported from this screen, never from the lists. */}
      {me.data?.pseudo && me.data.pseudo.toLowerCase() !== author.pseudo.toLowerCase() && (
        <ReportButton target={{ entry_id: entry.data.id }} label={t('social.report.entry')} />
      )}
    </section>
  )
}
