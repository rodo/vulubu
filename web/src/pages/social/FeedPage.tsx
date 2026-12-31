import { useTranslation } from 'react-i18next'
import { Link, useSearchParams } from 'react-router'
import { type SupportedWorkType } from '../../api/types'
import { useMyTypes } from '../../entries/myTypes'
import { PagedList } from '../../components/PagedList'
import { useApiClient } from '../../entries/context'
import { feedPage } from '../../social/api'
import { Badge } from '../../social/Badge'
import { SharedEntryCard } from '../../social/SharedEntryCard'
import { useRecommendationCount } from '../../social/useRecommendationCount'
import { usePagedEntries } from '../../social/usePaged'

/** SOC-2: the latest visible entries of the accounts I follow, all types or one. */
export function FeedPage() {
  const { t } = useTranslation()
  const client = useApiClient()
  const [params, setParams] = useSearchParams()
  const raw = params.get('type')
  // Issue #146: the kinds of works of my vulubu (the server leaves the others out).
  const mine = useMyTypes()
  const type = mine.includes(raw as SupportedWorkType) ? (raw as SupportedWorkType) : null
  const pending = useRecommendationCount()
  const query = usePagedEntries(['feed', type], (cursor) => feedPage(client, type, cursor))

  return (
    <section className="feed">
      <div className="entries-head">
        <h1>{t('social.feed.title')}</h1>
        <span className="inline">
          {/* SOC-10: the inbox of recommendations, with its badge (screen 13). */}
          <Link to="/inbox">
            {t('social.inbox.title')}
            <Badge count={pending} />
          </Link>
          <Link to="/people">{t('social.people.title')}</Link>
        </span>
      </div>
      <div className="tabs" role="group" aria-label={t('entries.typeFilter')}>
        {[null, ...mine].map((value) => (
          <button
            key={value ?? 'all'}
            type="button"
            className="tab"
            aria-pressed={value === type}
            onClick={() => setParams(value ? { type: value } : {}, { replace: true })}
          >
            {t(`entries.types.${value ?? 'all'}`)}
          </button>
        ))}
      </div>
      <PagedList
        query={query}
        label={t('social.feed.title')}
        render={(entry) => <SharedEntryCard entry={entry} />}
        empty={
          <>
            <p>{t('social.feed.empty')}</p>
            <Link to="/people" className="button">
              {t('social.people.title')}
            </Link>
          </>
        }
      />
    </section>
  )
}
