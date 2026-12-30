import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { Artwork } from '../components/Artwork'
import { Avatar } from '../components/Avatar'
import { RatingDisplay } from '../components/Ratings'
import { formatDate } from '../dates'
import { statusLabel } from '../entries/labels'
import type { SharedEntry } from './api'
import { QuickAdd } from './QuickAdd'

/**
 * Someone's visible entry, as the feed, user pages and work page show it. Shared texts are
 * plain text, never HTML. `showWork: false` on the work page (all cards are on that work);
 * `showAuthor: false` on the author's own page.
 */
export function SharedEntryCard({
  entry,
  showWork = true,
  showAuthor = true,
  quickAdd = true,
}: {
  entry: SharedEntry
  showWork?: boolean
  showAuthor?: boolean
  quickAdd?: boolean
}) {
  const { t, i18n } = useTranslation()
  const { work, author } = entry
  const status = statusLabel(t, entry.status ?? 'planned', work.type)
  return (
    <article className="shared-entry">
      {showAuthor && (
        <Link to={`/users/${encodeURIComponent(author.pseudo)}`} className="shared-author">
          <Avatar pseudo={author.pseudo} url={author.avatar_url} size={2} />
          <span>{author.pseudo}</span>
        </Link>
      )}
      <div className="shared-body">
        {showWork && (
          <Link
            to={`/works/${work.id}`}
            className="shared-artwork"
            tabIndex={-1}
            aria-hidden="true"
          >
            <Artwork work={work} small />
          </Link>
        )}
        <div className="shared-text">
          {showWork && (
            <h3 className="shared-title">
              <Link to={`/works/${work.id}`}>{work.title}</Link>
            </h3>
          )}
          {showWork && work.people.length > 0 && (
            <p className="hint">{work.people.slice(0, 3).join(', ')}</p>
          )}
          <p className="hint">
            <Link to={`/shared/${entry.id}`} className="shared-status">
              {status}
              {entry.finished_on && ` · ${formatDate(entry.finished_on, i18n.language)}`}
            </Link>
          </p>
          <div className="entry-ratings">
            <RatingDisplay kind="objective" value={entry.rating_objective ?? null} />
            <RatingDisplay kind="personal" value={entry.rating_personal ?? null} />
          </div>
          {entry.shared_note && <p className="prose">{entry.shared_note}</p>}
          {entry.quote && <blockquote className="prose">{entry.quote}</blockquote>}
        </div>
      </div>
      {quickAdd && <QuickAdd work={work} variant="split" />}
    </article>
  )
}
