import { useQuery } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate } from 'react-router'
import { ApiError } from '../../api/client'
import { Field } from '../../components/Field'
import { formatDate, todayIso } from '../../dates'
import { useApiClient } from '../../entries/context'
import type { Work } from '../../entries/types'
import { errorMessage } from '../../errors'
import { lookupShow } from '../../shows/api'
import { SHOW_KINDS, type ShowKind } from '../../shows/form'
import { useOnline } from '../../useOnline'
import type { Candidate } from '../../works/api'

/** Dates shown under a result: the next ones. */
const NEXT_DATES = 3

/**
 * Screen 3 for a show (OEU-14): a part of the title and the town, both required; results with
 * kind, place and next dates. A DATAtourisme result opens the show form prefilled; "not found?"
 * opens it empty.
 */
export function ShowSearch({
  initialTitle,
  initialCity,
  mine,
  onSearch,
  onOpen,
}: {
  initialTitle: string
  initialCity: string
  /** Work id → my entry id: which shows are already in my list. */
  mine: Map<string, string>
  onSearch: (params: Record<string, string>) => void
  onOpen: (workId: string, work?: Work) => void
}) {
  const { t, i18n } = useTranslation()
  const client = useApiClient()
  const online = useOnline()
  const navigate = useNavigate()
  const [title, setTitle] = useState(initialTitle)
  const [city, setCity] = useState(initialCity)
  const searched =
    initialTitle.trim().length >= 2 && initialCity.trim()
      ? { q: initialTitle.trim(), city: initialCity.trim() }
      : null

  const result = useQuery({
    queryKey: ['lookup-show', searched],
    queryFn: () => lookupShow(client, searched!.q, searched!.city),
    enabled: searched !== null && online,
    staleTime: 5 * 60_000,
    retry: false,
  })

  function submit(event: FormEvent) {
    event.preventDefault()
    if (title.trim().length < 2 || !city.trim()) return
    onSearch({ q: title.trim(), city: city.trim() })
  }

  function pick(candidate: Candidate) {
    if (candidate.work_id) onOpen(candidate.work_id)
    // The form fetches the venues known at its addresses, then lets me check and complete it.
    else navigate('/add/show', { state: { candidate } })
  }

  const today = todayIso()
  const kindOf = (details: Record<string, unknown>) => {
    const kind = details.kind as ShowKind
    return SHOW_KINDS.includes(kind) ? t(`shows.kinds.${kind}`) : null
  }
  const dates = (starts: (string | null)[]) => {
    const next = starts.filter((day): day is string => !!day && day >= today).sort()
    if (next.length === 0) return t('shows.noNextDate')
    const shown = next.slice(0, NEXT_DATES).map((day) => formatDate(day, i18n.language))
    return shown.join(', ') + (next.length > NEXT_DATES ? ` (+${next.length - NEXT_DATES})` : '')
  }
  const data = result.data
  const localIds = new Set(data?.local.map((work) => work.id))
  const external = data?.external.filter((c) => !c.work_id || !localIds.has(c.work_id)) ?? []

  const manual = new URLSearchParams()
  if (title.trim()) manual.set('title', title.trim())

  return (
    <>
      <form className="add-search" role="search" onSubmit={submit}>
        <Field
          label={`${t('add.titleField')} *`}
          type="search"
          value={title}
          autoComplete="off"
          maxLength={200}
          onChange={(event) => setTitle(event.target.value)}
        />
        <Field
          label={`${t('shows.town')} *`}
          value={city}
          autoComplete="address-level2"
          enterKeyHint="search"
          maxLength={200}
          onChange={(event) => setCity(event.target.value)}
        />
        <button type="submit" disabled={title.trim().length < 2 || !city.trim()}>
          {t('add.search')}
        </button>
      </form>

      {!online && <p className="hint">{t('add.offline')}</p>}
      {result.isFetching && <p role="status">{t('add.searching')}</p>}
      {result.isError && (
        <p className="form-error" role="alert">
          {result.error instanceof ApiError && result.error.code === 'throttled'
            ? t('add.throttled')
            : errorMessage(result.error, t)}
        </p>
      )}
      {data && !result.isFetching && (
        <section className="add-results" aria-label={t('add.results')}>
          {/* The local results answer alone (issue #77). */}
          {data.providers_failed && (
            <p className="form-error" role="alert">
              {t('shows.datatourismeDown')}
            </p>
          )}
          {data.local.length === 0 && external.length === 0 ? (
            <p className="empty">{t('shows.notFound')}</p>
          ) : (
            <ul className="results">
              {data.local.map((work) => {
                const next = work.performances.find((p) => p.starts_on && p.starts_on >= today)
                const venue = (next ?? work.performances[0])?.venue
                return (
                  <ShowResult
                    key={work.id}
                    title={work.title}
                    subtitle={[kindOf(work.details), venue?.name, venue?.city]}
                    dates={dates(work.performances.map((p) => p.starts_on))}
                    inList={mine.has(work.id)}
                    disabled={!online}
                    onPick={() => onOpen(work.id, work)}
                  />
                )
              })}
              {external.map((candidate) => {
                const next = candidate.performances.find((p) => p.starts_on && p.starts_on >= today)
                const place = (next ?? candidate.performances[0])?.place
                return (
                  <ShowResult
                    key={`${candidate.provider}:${candidate.external_id}`}
                    title={candidate.title}
                    subtitle={[kindOf(candidate.details), place?.street_address, place?.city]}
                    dates={dates(candidate.performances.map((p) => p.starts_on))}
                    inList={!!candidate.work_id && mine.has(candidate.work_id)}
                    disabled={!online}
                    onPick={() => pick(candidate)}
                  />
                )
              })}
            </ul>
          )}
        </section>
      )}

      <p className="manual-link">
        <Link to={`/add/show?${manual}`}>{t('add.manual')}</Link>
      </p>
    </>
  )
}

function ShowResult({
  title,
  subtitle,
  dates,
  inList,
  disabled,
  onPick,
}: {
  title: string
  subtitle: (string | null | undefined)[]
  dates: string
  inList: boolean
  disabled: boolean
  onPick: () => void
}) {
  const { t } = useTranslation()
  const line = subtitle.filter(Boolean).join(' · ')
  return (
    <li>
      <button type="button" className="result" onClick={onPick} disabled={disabled}>
        <span className="result-text">
          <span className="result-title">{title}</span>
          {line && <span className="hint">{line}</span>}
          <span className="hint">{dates}</span>
          {inList && <span className="badge">{t('add.inList')}</span>}
        </span>
      </button>
    </li>
  )
}
