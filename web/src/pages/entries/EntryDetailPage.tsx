import { useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useParams } from 'react-router'
import { Artwork } from '../../components/Artwork'
import { RatingDisplay } from '../../components/Ratings'
import { formatDate } from '../../dates'
import { bookshopLinks, isbn13Of } from '../../entries/bookshops'
import { useEntriesRepository } from '../../entries/context'
import { BorrowedNote } from '../../entries/BorrowedNote'
import { LoanSection } from '../../entries/LoanSection'
import { seenOnText, statusLabel } from '../../entries/labels'
import { bookDetails, seriesDetails, videoDetails, type Entry } from '../../entries/types'
import { errorMessage } from '../../errors'
import { ShareWorkButton } from '../../social/ShareWorkButton'
import { ShowBlock } from '../../shows/ShowBlock'
import { useOnline } from '../../useOnline'
import { missingBookFields } from '../../works/fill'
import { useEntry } from './useEntry'

/** The detail of one of my entries (read only), with edit and delete. */
export function EntryDetailPage() {
  const { id } = useParams()
  const { t } = useTranslation()
  const { entry } = useEntry(id)
  if (entry === undefined) return <p role="status">{t('common.loading')}</p>
  if (entry === null) {
    return (
      <section>
        <h1>{t('entry.notFound')}</h1>
        <Link to="/">{t('entry.backToList')}</Link>
      </section>
    )
  }
  return <EntryDetail entry={entry} />
}

function EntryDetail({ entry }: { entry: Entry }) {
  const { t, i18n } = useTranslation()
  const navigate = useNavigate()
  const repository = useEntriesRepository()
  const online = useOnline()
  const [confirming, setConfirming] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const { work } = entry
  const book = bookDetails(work)
  const series = seriesDetails(work)
  const video = videoDetails(work)
  const shops = book ? bookshopLinks(isbn13Of(book.isbn13, book.isbn10)) : []

  async function remove() {
    setBusy(true)
    setError(null)
    try {
      await repository.remove(entry.id)
      navigate('/', { replace: true })
    } catch (caught) {
      setError(caught)
      setBusy(false)
    }
  }

  const specifics: [string, string][] = []
  if (entry.book_format)
    specifics.push([t('entry.fields.book_format'), t(`bookFormats.${entry.book_format}`)])
  // Issue #139: the medium, then the platform of my latest viewing ("Streaming · Netflix").
  const seenOn = seenOnText(entry, t)
  if (seenOn)
    specifics.push([t(entry.medium ? 'entry.fields.medium' : 'viewings.platform'), seenOn])
  if (entry.language_version) {
    specifics.push([
      t('entry.fields.language_version'),
      t(`languageVersions.${entry.language_version}`),
    ])
  }
  if (series) {
    specifics.push([
      t('entry.fields.seasons_watched'),
      entry.seasons_watched?.length ? entry.seasons_watched.join(', ') : t('entry.wholeSeries'),
    ])
  }

  return (
    <article className="entry-detail">
      <Link to="/" className="back">
        {t('entry.backToList')}
      </Link>
      <div className="entry-detail-head">
        <Artwork work={work} />
        <div>
          <h1>{work.title}</h1>
          {work.original_title && work.original_title !== work.title && (
            <p className="hint" lang={work.original_language ?? undefined}>
              {work.original_title}
            </p>
          )}
          {work.people.length > 0 && <p>{work.people.join(', ')}</p>}
          <p className="hint">
            {[t(`entries.typeNames.${work.type}`), work.year].filter(Boolean).join(' · ')}
          </p>
          {book && (book.publisher || book.collection || book.kind) && (
            <p className="hint">
              {[book.kind && t(`bookKinds.${book.kind}`), book.publisher, book.collection]
                .filter(Boolean)
                .join(' · ')}
            </p>
          )}
          <p>
            <Link to={`/works/${entry.work.id}`}>{t('social.work.open')}</Link>
          </p>
          {online && missingBookFields(entry).length > 0 && (
            <p>
              <Link to={`/entries/${entry.id}/book`}>{t('fill.link')}</Link>
            </p>
          )}
          {video?.url && /^https?:\/\//.test(video.url) && (
            <p>
              <a href={video.url} target="_blank" rel="noopener noreferrer">
                {t('entry.watchVideo')}
              </a>
            </p>
          )}
        </div>
      </div>

      <dl className="entry-fields">
        <Pair label={t('entry.fields.status')}>
          {statusLabel(t, entry.status ?? 'planned', work.type)}
          {entry.finished_on && ` · ${formatDate(entry.finished_on, i18n.language)}`}
        </Pair>
        {entry.rating_objective != null && (
          <Pair label={t('rating.objective.label')}>
            <RatingDisplay kind="objective" value={entry.rating_objective} />
          </Pair>
        )}
        {entry.rating_personal != null && (
          <Pair label={t('rating.personal.label')}>
            <RatingDisplay kind="personal" value={entry.rating_personal} />
          </Pair>
        )}
        {specifics.map(([label, value]) => (
          <Pair key={label} label={label}>
            {value}
          </Pair>
        ))}
        <Pair label={t('entry.fields.visibility')}>
          {t(`visibility.${entry.visibility ?? 'private'}`)}
        </Pair>
        {entry.tags.length > 0 && (
          <Pair label={t('entry.fields.tags')}>
            <ul className="tags">
              {entry.tags.map((tag) => (
                <li key={tag}>
                  <Link to={`/?tag=${encodeURIComponent(tag)}&types=all`}>{tag}</Link>
                </li>
              ))}
            </ul>
          </Pair>
        )}
      </dl>

      {/* Text from the API is always shown as text, never as HTML (docs/pwa.md § 6). */}
      {entry.review && (
        <section className="entry-text-block">
          <h2>{t('entry.fields.review')}</h2>
          <p className="hint">{t('entry.reviewPrivate')}</p>
          <p className="prose">{entry.review}</p>
        </section>
      )}
      {entry.shared_note && (
        <section className="entry-text-block">
          <h2>{t('entry.fields.shared_note')}</h2>
          <p className="prose">{entry.shared_note}</p>
        </section>
      )}
      {entry.quote && <blockquote className="prose">{entry.quote}</blockquote>}

      {/* Issue #107: the show, its performances, mine marked. */}
      <ShowBlock
        work={work}
        seen={entry.performance_id}
        completeTo={online ? `/works/${work.id}/show-details` : undefined}
        addPerformanceTo={online ? `/works/${work.id}/performances/new` : undefined}
      />

      {/* FIC-8: only a book is lent. */}
      {work.type === 'book' && <BorrowedNote workId={work.id} />}
      {work.type === 'book' && <LoanSection entry={entry} />}

      {shops.length > 0 && (
        <section className="entry-text-block">
          <h2>{t('entry.buy')}</h2>
          <ul className="bookshops">
            {shops.map((shop) => (
              <li key={shop.name}>
                <a href={shop.url} target="_blank" rel="noopener noreferrer">
                  {shop.name}
                </a>
              </li>
            ))}
          </ul>
        </section>
      )}

      <p className="share-actions">
        <Link to={`/works/${entry.work.id}/recommend`} className="button outline">
          {t('social.recommend.button')}
        </Link>{' '}
        <ShareWorkButton entry={entry} />
      </p>

      <div className="actions">
        {!online && <p className="hint">{t('common.offlineWrites')}</p>}
        {online ? (
          <Link to={`/entries/${entry.id}/edit`} className="button">
            {t('entry.edit')}
          </Link>
        ) : (
          <button type="button" disabled>
            {t('entry.edit')}
          </button>
        )}
        {confirming ? (
          <div className="confirm" role="group" aria-label={t('entry.deleteConfirm')}>
            <p>{t('entry.deleteConfirm')}</p>
            <button type="button" className="danger" onClick={remove} disabled={busy || !online}>
              {t('entry.delete')}
            </button>
            <button type="button" className="link" onClick={() => setConfirming(false)}>
              {t('common.cancel')}
            </button>
          </div>
        ) : (
          <button
            type="button"
            className="secondary"
            onClick={() => setConfirming(true)}
            disabled={!online}
          >
            {t('entry.delete')}
          </button>
        )}
        {error !== null && (
          <p className="form-error" role="alert">
            {errorMessage(error, t)}
          </p>
        )}
      </div>
    </article>
  )
}

function Pair({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="pair">
      <dt>{label}</dt>
      <dd>{children}</dd>
    </div>
  )
}
