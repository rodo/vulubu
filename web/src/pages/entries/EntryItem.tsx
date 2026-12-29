import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { Artwork } from '../../components/Artwork'
import { RatingDisplay } from '../../components/Ratings'
import { formatDate } from '../../dates'
import { statusLabel } from '../../entries/labels'
import type { Entry } from '../../entries/types'

/** One entry of "My entries", as a row of the list or a tile of the grid. */
export function EntryItem({ entry, layout }: { entry: Entry; layout: 'list' | 'grid' }) {
  const { t, i18n } = useTranslation()
  const { work } = entry
  return (
    <li className={`entry-item ${layout}`}>
      <Link to={`/entries/${entry.id}`} className="entry-link">
        <Artwork work={work} small={layout === 'list'} />
        <span className="entry-text">
          <span className="entry-title">{work.title}</span>
          {layout === 'list' && work.people[0] && (
            <span className="entry-person">{work.people[0]}</span>
          )}
          <span className="entry-status">
            {statusLabel(t, entry.status ?? 'planned', work.type)}
            {entry.finished_on && ` · ${formatDate(entry.finished_on, i18n.language)}`}
          </span>
          {layout === 'list' && (
            <span className="entry-ratings">
              <RatingDisplay kind="objective" value={entry.rating_objective} />
              <RatingDisplay kind="personal" value={entry.rating_personal} />
            </span>
          )}
        </span>
      </Link>
    </li>
  )
}
