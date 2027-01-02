import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Link, useParams } from 'react-router'
import type { TFunction } from 'i18next'
import { ApiError } from '../../api/client'
import { Artwork } from '../../components/Artwork'
import { PagedList } from '../../components/PagedList'
import { bookshopLinks, isbn13Of } from '../../entries/bookshops'
import { useApiClient, useMyEntries } from '../../entries/context'
import {
  bookDetails,
  seriesDetails,
  videoDetails,
  type FilmDetails,
  type Work,
} from '../../entries/types'
import { errorMessage } from '../../errors'
import { fetchWorkDetail, workEntriesPage, type WorkDetail } from '../../social/api'
import { QuickAdd } from '../../social/QuickAdd'
import { myEntryFor } from '../../social/quickAdd'
import { ShowBlock } from '../../shows/ShowBlock'
import { ReportButton } from '../../social/ReportForm'
import { ShareButton } from '../../social/ShareButton'
import { SharedEntryCard } from '../../social/SharedEntryCard'
import { usePagedEntries } from '../../social/usePaged'
import { hasViewings } from '../../viewings/platforms'
import { ViewingsSection } from '../../viewings/ViewingsSection'

const PLATFORMS: Record<string, string> = {
  youtube: 'YouTube',
  vimeo: 'Vimeo',
  dailymotion: 'Dailymotion',
}

/** SOC-3 (screen 6): a work, the community's averages, and the shared entries on it. */
export function WorkPage() {
  const { id = '' } = useParams()
  const { t } = useTranslation()
  const client = useApiClient()
  const work = useQuery({
    queryKey: ['work-detail', id],
    queryFn: () => fetchWorkDetail(client, id),
    retry: (count, error) => !(error instanceof ApiError && error.status === 404) && count < 2,
  })
  if (work.isPending) return <p role="status">{t('common.loading')}</p>
  if (work.isError) {
    const missing = work.error instanceof ApiError && work.error.status === 404
    return (
      <section>
        <h1>{missing ? t('social.work.notFound') : errorMessage(work.error, t)}</h1>
        <Link to="/">{t('entry.backToList')}</Link>
      </section>
    )
  }
  return <WorkView work={work.data} />
}

/** The characteristics of the type, as label/value pairs. */
function characteristics(work: Work, t: TFunction): [string, string][] {
  const pairs: [string, string][] = []
  const book = bookDetails(work)
  if (book) {
    if (book.kind) pairs.push([t('manual.fields.kind'), t(`bookKinds.${book.kind}`)])
    if (book.publisher) pairs.push([t('manual.fields.publisher'), book.publisher])
    if (book.collection) pairs.push([t('manual.fields.collection'), book.collection])
    if (book.translators?.length)
      pairs.push([t('social.work.translators'), book.translators.join(', ')])
    if (book.page_count) pairs.push([t('manual.fields.number.book'), String(book.page_count)])
    if (book.isbn13) pairs.push([t('manual.fields.isbn'), book.isbn13])
  }
  if (work.type === 'film') {
    const film = work.details as FilmDetails
    if (film.runtime_minutes)
      pairs.push([t('manual.fields.number.film'), String(film.runtime_minutes)])
  }
  const series = seriesDetails(work)
  if (series) {
    if (series.network) pairs.push([t('social.work.network'), series.network])
    if (series.season_count)
      pairs.push([t('manual.fields.number.series'), String(series.season_count)])
    if (series.first_year) {
      const years =
        series.last_year && series.last_year !== series.first_year
          ? `${series.first_year}–${series.last_year}`
          : String(series.first_year)
      pairs.push([t('social.work.years'), years])
    }
  }
  const video = videoDetails(work)
  if (video) {
    if (video.channel) pairs.push([t('social.work.channel'), video.channel])
    if (video.duration_seconds) {
      const minutes = Math.floor(video.duration_seconds / 60)
      const seconds = String(video.duration_seconds % 60).padStart(2, '0')
      pairs.push([t('social.work.duration'), `${minutes}:${seconds}`])
    }
  }
  return pairs
}

function WorkView({ work }: { work: WorkDetail }) {
  const { t, i18n } = useTranslation()
  const client = useApiClient()
  const entries = usePagedEntries(['work-entries', work.id], (cursor) =>
    workEntriesPage(client, work.id, cursor),
  )
  const book = bookDetails(work)
  const video = videoDetails(work)
  const shops = book ? bookshopLinks(isbn13Of(book.isbn13, book.isbn10)) : []
  const average = new Intl.NumberFormat(i18n.language, {
    minimumFractionDigits: 1,
    maximumFractionDigits: 1,
  })
  const { stats } = work
  const pairs = characteristics(work, t)
  const path = `/works/${work.id}`
  const { entries: mine } = useMyEntries()
  const inMyList = myEntryFor(mine, work.id) !== null

  return (
    <article className="work-page">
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
          {video?.url && /^https?:\/\//.test(video.url) && (
            <p>
              <a href={video.url} target="_blank" rel="noopener noreferrer">
                {video.platform && PLATFORMS[video.platform]
                  ? t('social.work.watchOn', { platform: PLATFORMS[video.platform] })
                  : t('entry.watchVideo')}
              </a>
            </p>
          )}
          {/* SOC-9: on the work page the quick add is in the header only (decision 24). */}
          <QuickAdd work={work} variant="buttons" />
          <p className="inline">
            {/* SOC-10: recommend it to mutual follows (screen 12). */}
            <Link to={`/works/${work.id}/recommend`}>{t('social.recommend.button')}</Link>
            <ShareButton path={path} title={work.title} />
          </p>
        </div>
      </div>

      <section className="work-stats" aria-label={t('social.work.community')}>
        <p>
          {t(work.type === 'book' ? 'social.work.readers' : 'social.work.viewers', {
            count: stats.entry_count,
          })}
        </p>
        {stats.rating_objective_avg != null && (
          <p>
            {t('social.work.avgObjective', { value: average.format(stats.rating_objective_avg) })}
          </p>
        )}
        {stats.rating_personal_avg != null && (
          <p>
            {t('social.work.avgPersonal', { value: average.format(stats.rating_personal_avg) })}
          </p>
        )}
      </section>

      {pairs.length > 0 && (
        <dl className="entry-fields">
          {pairs.map(([label, value]) => (
            <div key={label} className="pair">
              <dt>{label}</dt>
              <dd>{value}</dd>
            </div>
          ))}
        </dl>
      )}
      {work.synopsis && <p className="prose">{work.synopsis}</p>}
      {/* OEU-18: a show in my list is completed (empty fields only), else reported. */}
      <ShowBlock
        work={work}
        completeTo={inMyList ? `${path}/show-details` : undefined}
        addPerformanceTo={`${path}/performances/new`}
      />
      {/* OEU-10: the publisher or collection of a book may be wrong. */}
      {(book || (work.type === 'show' && !inMyList)) && (
        <ReportButton
          target={{ work_id: work.id }}
          label={t('social.report.wrongInfo')}
          wrongInfo
        />
      )}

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

      {/* Issue #139: where people watched this film or series (SOC-13). */}
      {hasViewings(work.type) && <ViewingsSection workId={work.id} />}

      <section className="entry-text-block">
        <h2>{t('social.work.sharedEntries')}</h2>
        <PagedList
          query={entries}
          label={t('social.work.sharedEntries')}
          render={(entry) => <SharedEntryCard entry={entry} showWork={false} quickAdd={false} />}
          empty={<p>{t('social.work.noEntries')}</p>}
        />
      </section>

      {/* § 7: the credit due for data under an open licence (BnF, DATAtourisme). */}
      {work.attribution && (
        <p className="hint attribution">
          {t('social.work.source', { source: work.attribution.source })}
          {work.attribution.producer && ` (${work.attribution.producer})`} ·{' '}
          {work.attribution.license}
        </p>
      )}
    </article>
  )
}
