import { useTranslation } from 'react-i18next'
import { Link, useLocation } from 'react-router'
import type { Work } from '../entries/types'
import {
  credits,
  missingShowFields,
  orderedPerformances,
  performanceText,
  showDetails,
  showKind,
} from './display'

/**
 * Screens 5, 6 and 11 (OEU-18): kind, people with their labels, company, duration, the link to
 * the show's page, then the performances, upcoming first. [seen] marks the entry's.
 * [completeTo] adds the link to complete the empty fields while one is; [addPerformanceTo]
 * the link to add a performance.
 */
export function ShowBlock({
  work,
  seen,
  completeTo,
  addPerformanceTo,
}: {
  work: Work
  seen?: string | null
  completeTo?: string
  addPerformanceTo?: string
}) {
  const { t, i18n } = useTranslation()
  // The pages of OEU-18 come back here once done.
  const from = { from: useLocation().pathname }
  const details = showDetails(work)
  if (!details) return null
  const kind = showKind(details)
  const facts = [
    kind && t(`shows.kinds.${kind}`),
    details.duration_minutes && t('shows.block.minutes', { count: details.duration_minutes }),
  ].filter(Boolean)
  const url = details.url?.trim()
  const performances = orderedPerformances(work.performances)

  return (
    <section className="entry-text-block show-block" aria-label={t('shows.block.label')}>
      {facts.length > 0 && <p>{facts.join(' · ')}</p>}
      {credits(details).map(([role, names]) => (
        <p key={role}>{t(`shows.block.credits.${role}`, { names: names.join(', ') })}</p>
      ))}
      {details.company?.trim() && (
        <p>{t('shows.block.credits.company', { names: details.company.trim() })}</p>
      )}
      {url && /^https?:\/\//.test(url) && (
        <p>
          <a href={url} target="_blank" rel="noopener noreferrer">
            {t('shows.block.pageLink')}
          </a>
        </p>
      )}
      {completeTo && missingShowFields(work) && (
        <p>
          <Link to={completeTo} state={from}>
            {t('shows.complete.link')}
          </Link>
        </p>
      )}
      <h2>{t('shows.performances')}</h2>
      {performances.length === 0 ? (
        <p className="hint">{t('shows.block.noPerformance')}</p>
      ) : (
        <ul className="performance-list">
          {performances.map((performance) => {
            const text = [
              performanceText(performance, i18n.language),
              performance.canceled && t('shows.block.canceled'),
            ]
              .filter(Boolean)
              .join(' · ')
            return (
              <li
                key={performance.id}
                className={performance.canceled ? 'canceled' : undefined}
                aria-current={performance.id === seen ? 'true' : undefined}
              >
                {performance.id === seen ? (
                  <strong>{t('shows.block.seen', { text })}</strong>
                ) : (
                  text
                )}
              </li>
            )
          })}
        </ul>
      )}
      {addPerformanceTo && (
        <p>
          <Link to={addPerformanceTo} state={from} className="button outline">
            {t('shows.addPerformance')}
          </Link>
        </p>
      )}
    </section>
  )
}
