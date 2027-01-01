import { useQuery } from '@tanstack/react-query'
import { useRef, useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate, useSearchParams } from 'react-router'
import { ApiError } from '../../api/client'
import { Field, SelectField } from '../../components/Field'
import { SuggestInput } from '../../components/SuggestInput'
import { formatDate } from '../../dates'
import { useApiClient } from '../../entries/context'
import { errorMessage } from '../../errors'
import { createShow, prepareShow, suggestNames } from '../../shows/api'
import {
  emptyShow,
  isValidShow,
  keptPerformances,
  newPerformance,
  performanceProblems,
  rolesFor,
  SHOW_KINDS,
  SHOW_LIMITS,
  showProblems,
  type PerformanceValues,
  type ShowKind,
  type ShowValues,
  type VenueChoice,
  venueText,
} from '../../shows/form'
import { NameListField, PerformanceCard, TextArea } from '../../shows/ShowFields'
import { useOnline } from '../../useOnline'
import type { Candidate } from '../../works/api'

/**
 * Screen 15 (OEU-15): a show typed by hand, or prefilled from a DATAtourisme result picked in
 * the search (OEU-14), then its new entry.
 */
export function ShowFormPage() {
  const { t } = useTranslation()
  const client = useApiClient()
  const [params] = useSearchParams()
  const location = useLocation()
  const candidate = (location.state as { candidate?: Candidate } | null)?.candidate
  const prepared = useQuery({
    queryKey: ['show-form', candidate?.provider, candidate?.external_id],
    queryFn: () => prepareShow(client, candidate!),
    enabled: !!candidate,
    staleTime: Infinity,
    gcTime: 0,
    retry: false,
  })

  if (!candidate) return <ShowForm initial={emptyShow(params.get('title') ?? '')} />
  if (!prepared.data) {
    return (
      <section className="show-form">
        <h1>{t('shows.formTitle')}</h1>
        <p role="status">{t('add.opening')}</p>
      </section>
    )
  }
  return <ShowForm initial={prepared.data} />
}

function ShowForm({ initial }: { initial: ShowValues }) {
  const { t, i18n } = useTranslation()
  const client = useApiClient()
  const online = useOnline()
  const navigate = useNavigate()
  const [values, setValues] = useState(initial)
  const [checked, setChecked] = useState(false)
  const [serverError, setServerError] = useState<unknown>(null)
  const [busy, setBusy] = useState(false)
  // The new venues already on the server (a save that failed after creating them).
  const created = useRef(new Set<string>())

  function set<K extends keyof ShowValues>(name: K, value: ShowValues[K]) {
    setValues((current) => ({ ...current, [name]: value }))
  }

  function editPerformance(id: string, change: (p: PerformanceValues) => PerformanceValues) {
    setValues((current) => ({
      ...current,
      performances: current.performances.map((p) => (p.id === id ? change(p) : p)),
    }))
  }

  /**
   * A new venue is shared by the performances at the same address: edited in all of them. Once
   * created by a save that failed, an edited venue takes a new id: the server keeps the venue
   * as first created, and would ignore the change.
   */
  function editVenue(venue: VenueChoice) {
    const edited = created.current.has(venue.id) ? { ...venue, id: crypto.randomUUID() } : venue
    setValues((current) => ({
      ...current,
      performances: current.performances.map((p) =>
        p.venue?.id === venue.id ? { ...p, venue: edited } : p,
      ),
    }))
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    setChecked(true)
    setServerError(null)
    if (!isValidShow(values)) return
    setBusy(true)
    try {
      const work = await createShow(client, values, (id) => created.current.add(id))
      navigate(`/entries/new?work=${work.id}`, { state: { work }, replace: true })
    } catch (caught) {
      setServerError(caught)
      setBusy(false)
    }
  }

  const problems = checked ? showProblems(values) : []
  const has = (problem: string) => problems.includes(problem as never)
  const kept = keptPerformances(values)
  const anyProblem =
    problems.length > 0 || (checked && kept.some((p) => performanceProblems(p).length > 0))
  const serverText =
    serverError instanceof ApiError && serverError.status === 400
      ? (Object.values(serverError.fieldErrors)[0] ?? errorMessage(serverError, t))
      : serverError !== null
        ? errorMessage(serverError, t)
        : null

  return (
    <section className="show-form">
      <h1>{t('shows.formTitle')}</h1>
      {values.datatourismeUuid && (
        <div className="banner">
          <p>{t('shows.fromDatatourisme')}</p>
          <p className="hint">
            {[t('shows.datatourismeSource'), values.producer, t('shows.license')]
              .filter(Boolean)
              .join(' · ')}
          </p>
        </div>
      )}
      <p className="hint">{t('manual.requiredHint')}</p>
      <form className="entry-form" onSubmit={submit} noValidate>
        <Field
          label={`${t('manual.fields.title')} *`}
          value={values.title}
          required
          maxLength={SHOW_LIMITS.title}
          error={has('title') ? t('shows.problems.title') : undefined}
          onChange={(event) => set('title', event.target.value)}
        />
        <SelectField
          label={t('shows.kind')}
          value={values.kind}
          options={[
            ['', t('entry.form.notSet')],
            ...SHOW_KINDS.map((kind) => [kind, t(`shows.kinds.${kind}`)] as [string, string]),
          ]}
          onChange={(value) => set('kind', value as ShowKind | '')}
        />
        <TextArea
          label={t('shows.synopsis')}
          value={values.synopsis}
          maxLength={SHOW_LIMITS.synopsis}
          onChange={(value) => set('synopsis', value)}
        />
        <Field
          label={t('shows.duration')}
          value={values.duration}
          inputMode="numeric"
          maxLength={5}
          error={has('duration') ? t('shows.problems.duration') : undefined}
          onChange={(event) => set('duration', event.target.value.replace(/\D/g, ''))}
        />
        <Field
          label={t('shows.url')}
          type="url"
          value={values.url}
          maxLength={SHOW_LIMITS.url}
          error={has('url') ? t('shows.problems.url') : undefined}
          onChange={(event) => set('url', event.target.value)}
        />
        {rolesFor(values.kind).map((role) => (
          <NameListField
            key={role}
            role={role}
            names={values.names[role] ?? []}
            onChange={(names) => set('names', { ...values.names, [role]: names })}
          />
        ))}
        <SuggestInput
          label={t('shows.company')}
          value={values.company}
          maxLength={SHOW_LIMITS.text}
          fetch={(q) => suggestNames(client, 'company', q)}
          itemText={(name) => name}
          itemKey={(name) => name}
          onPick={(name) => set('company', name)}
          onChange={(value) => set('company', value)}
        />

        <fieldset className="performances">
          <legend>{t('shows.performances')} *</legend>
          {has('performanceMissing') && (
            <p className="field-error">{t('shows.problems.performance')}</p>
          )}
          {values.performances.map((performance, index) =>
            performance.fromDatatourisme && !performance.included ? (
              // A DATAtourisme date not kept: one line, checked to keep it (issue #79).
              <label key={performance.id} className="choice">
                <input
                  type="checkbox"
                  checked={false}
                  onChange={() =>
                    editPerformance(performance.id, (p) => ({ ...p, included: true }))
                  }
                />
                <span>
                  {[
                    performance.date
                      ? formatDate(performance.date, i18n.language)
                      : t('shows.noDate'),
                    performance.startsAt,
                    venueText(performance.venue),
                  ]
                    .filter(Boolean)
                    .join(' · ')}
                </span>
              </label>
            ) : (
              <PerformanceCard
                key={performance.id}
                index={index}
                performance={performance}
                problems={checked ? performanceProblems(performance) : []}
                removable={!performance.fromDatatourisme && kept.length > 1}
                contactName={values.contactName}
                onEdit={(change) => editPerformance(performance.id, change)}
                onEditVenue={editVenue}
                onRemove={() =>
                  set(
                    'performances',
                    values.performances.filter((p) => p.id !== performance.id),
                  )
                }
              />
            ),
          )}
          <button
            type="button"
            className="outline"
            onClick={() => set('performances', [...values.performances, newPerformance()])}
          >
            {t('shows.addPerformance')}
          </button>
        </fieldset>

        {anyProblem && (
          <p className="form-error" role="alert">
            {t('shows.problems.summary')}
          </p>
        )}
        {serverText && (
          <p className="form-error" role="alert">
            {serverText}
          </p>
        )}
        {!online && <p className="hint">{t('common.offlineWrites')}</p>}
        <div className="actions">
          <button type="submit" disabled={busy || !online}>
            {t('manual.next')}
          </button>
          <button type="button" className="link" onClick={() => navigate(-1)}>
            {t('common.cancel')}
          </button>
        </div>
      </form>
    </section>
  )
}
