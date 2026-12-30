import { useTranslation } from 'react-i18next'
import { Link, useSearchParams } from 'react-router'
import { SUPPORTED_WORK_TYPES, type SupportedWorkType } from '../../api/types'
import { PagedList } from '../../components/PagedList'
import { useApiClient } from '../../entries/context'
import { feedPage } from '../../social/api'
import { SharedEntryCard } from '../../social/SharedEntryCard'
import { usePagedEntries } from '../../social/usePaged'

/** SOC-2: the latest visible entries of the accounts I follow, all types or one. */
export function FeedPage() {
  const { t } = useTranslation()
  const client = useApiClient()
  const [params, setParams] = useSearchParams()
  const raw = params.get('type')
  const type = SUPPORTED_WORK_TYPES.includes(raw as SupportedWorkType)
    ? (raw as SupportedWorkType)
    : null
  const query = usePagedEntries(['feed', type], (cursor) => feedPage(client, type, cursor))

  return (
    <section className="feed">
      <div className="entries-head">
        <h1>{t('social.feed.title')}</h1>
        <Link to="/people">{t('social.people.title')}</Link>
      </div>
      <div className="tabs" role="group" aria-label={t('entries.typeFilter')}>
        {[null, ...SUPPORTED_WORK_TYPES].map((value) => (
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
