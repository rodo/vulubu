import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useId, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate } from 'react-router'
import { Artwork } from '../../components/Artwork'
import { Avatar } from '../../components/Avatar'
import { formatDate } from '../../dates'
import { useApiClient, useMyEntries } from '../../entries/context'
import { statusLabel } from '../../entries/labels'
import { errorMessage } from '../../errors'
import { useOnline } from '../../useOnline'
import { BlockButton } from '../../social/BlockButton'
import {
  answerRecommendation,
  fetchRecommendations,
  type Recommendation,
} from '../../social/moderation'
import { myEntryFor } from '../../social/quickAdd'
import { ReportButton } from '../../social/ReportForm'

/** SOC-10, screen 13: the recommendations waiting for my answer. */
export function InboxPage() {
  const { t } = useTranslation()
  const client = useApiClient()
  const list = useQuery({
    queryKey: ['recommendations', 'list'],
    queryFn: () => fetchRecommendations(client),
    staleTime: 0,
  })

  return (
    <section className="inbox">
      <h1>{t('social.inbox.title')}</h1>
      {list.isPending && <p role="status">{t('common.loading')}</p>}
      {list.isError && (
        <div className="banner" role="alert">
          <p>{errorMessage(list.error, t)}</p>
          <button type="button" className="link" onClick={() => void list.refetch()}>
            {t('common.retry')}
          </button>
        </div>
      )}
      {list.data &&
        (list.data.length === 0 ? (
          <p className="empty">{t('social.inbox.empty')}</p>
        ) : (
          <ul className="shared-list" aria-label={t('social.inbox.title')}>
            {list.data.map((item) => (
              <li key={item.id}>
                <RecommendationItem item={item} />
              </li>
            ))}
          </ul>
        ))}
    </section>
  )
}

function RecommendationItem({ item }: { item: Recommendation }) {
  const { t, i18n } = useTranslation()
  const client = useApiClient()
  const queries = useQueryClient()
  const navigate = useNavigate()
  const online = useOnline()
  const { entries } = useMyEntries()
  const menuId = useId()
  const [menu, setMenu] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const { sender, work } = item
  const mine = myEntryFor(entries, work.id)

  async function answer(value: 'accept' | 'decline') {
    setBusy(true)
    setError(null)
    try {
      await answerRecommendation(client, item.id, value)
      await queries.invalidateQueries({ queryKey: ['recommendations'] })
    } catch (caught) {
      setError(caught)
      setBusy(false)
    }
  }

  return (
    <article className="shared-entry recommendation">
      <p className="shared-author">
        <Link to={`/users/${encodeURIComponent(sender.pseudo)}`} className="shared-author">
          <Avatar pseudo={sender.pseudo} url={sender.avatar_url} size={2} />
          <span>{sender.pseudo}</span>
        </Link>
        <span className="hint">{formatDate(item.created_at.slice(0, 10), i18n.language)}</span>
      </p>
      <div className="shared-body">
        <Link to={`/works/${work.id}`} className="shared-artwork" tabIndex={-1} aria-hidden="true">
          <Artwork work={work} small />
        </Link>
        <div className="shared-text">
          <h3 className="shared-title">
            <Link to={`/works/${work.id}`}>{work.title}</Link>
          </h3>
          {work.people.length > 0 && <p className="hint">{work.people.slice(0, 3).join(', ')}</p>}
          {/* Plain text, never HTML. */}
          {item.message && <p className="prose">{item.message}</p>}
        </div>
      </div>
      <div className="inline">
        {mine ? (
          <>
            <Link to={`/entries/${mine.id}`} className="in-list">
              {t('social.inList', { status: statusLabel(t, mine.status ?? 'planned', work.type) })}
            </Link>
            {/* Already in my list: OK accepts it without a second entry. */}
            <button type="button" onClick={() => void answer('accept')} disabled={busy || !online}>
              {t('social.inbox.ok')}
            </button>
          </>
        ) : (
          <button
            type="button"
            // The entry, once on the server, accepts the recommendation (whatever the path).
            onClick={() => void navigate(`/entries/new?work=${work.id}`, { state: { work } })}
            disabled={!online}
          >
            {t('social.inbox.accept')}
          </button>
        )}
        <button
          type="button"
          className="outline"
          onClick={() => void answer('decline')}
          disabled={busy || !online}
        >
          {t('social.inbox.decline')}
        </button>
        <button
          type="button"
          className="link"
          aria-expanded={menu}
          aria-controls={menuId}
          onClick={() => setMenu(!menu)}
        >
          {t('social.inbox.more')}
        </button>
      </div>
      {menu && (
        <div id={menuId} className="more-actions">
          <ReportButton
            target={{ recommendation_id: item.id }}
            label={t('social.report.recommendation')}
          />
          <BlockButton pseudo={sender.pseudo} blocked={false} />
        </div>
      )}
      {error !== null && (
        <p className="form-error" role="alert">
          {errorMessage(error, t)}
        </p>
      )}
    </article>
  )
}
