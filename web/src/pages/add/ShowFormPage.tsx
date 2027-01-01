import { useQuery } from '@tanstack/react-query'
import { useId, useRef, useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate, useSearchParams } from 'react-router'
import { ApiError } from '../../api/client'
import { Described, Field, SelectField } from '../../components/Field'
import { SuggestInput } from '../../components/SuggestInput'
import { formatDate } from '../../dates'
import { useApiClient } from '../../entries/context'
import { errorMessage } from '../../errors'
import { createShow, prepareShow, searchVenues, suggestNames } from '../../shows/api'
import {
  emptyShow,
  isValidShow,
  keptPerformances,
  knownVenue,
  newPerformance,
  newVenue,
  performanceProblems,
  rolesFor,
  SHOW_KINDS,
  SHOW_LIMITS,
  showProblems,
  SUGGEST_ROLE,
  type PerformanceProblem,
  type PerformanceValues,
  type ShowKind,
  type ShowRole,
  type ShowValues,
  type Venue,
  type VenueChoice,
} from '../../shows/form'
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

function venueText(venue: VenueChoice | null): string {
  return venue ? [venue.name, venue.city].filter(Boolean).join(', ') : ''
}

function TextArea({
  label,
  value,
  maxLength,
  onChange,
}: {
  label: string
  value: string
  maxLength: number
  onChange: (value: string) => void
}) {
  const id = useId()
  return (
    <Described id={id} label={label}>
      <textarea
        id={id}
        rows={4}
        value={value}
        maxLength={maxLength}
        onChange={(event) => onChange(event.target.value)}
      />
    </Described>
  )
}

/** OEU-16: the names of one role, each removable, the next one typed with suggestions. */
function NameListField({
  role,
  names,
  onChange,
}: {
  role: ShowRole
  names: string[]
  onChange: (names: string[]) => void
}) {
  const { t } = useTranslation()
  const client = useApiClient()
  const [text, setText] = useState('')

  function add(name: string) {
    const clean = name.trim().slice(0, SHOW_LIMITS.name)
    const known = names.some((n) => n.toLowerCase() === clean.toLowerCase())
    if (clean && !known && names.length < SHOW_LIMITS.names) onChange([...names, clean])
    setText('')
  }

  const label = t(`shows.roles.${role}`)
  return (
    <div className="names" role="group" aria-label={label}>
      {names.length > 0 && (
        <ul className="chips">
          {names.map((name) => (
            <li key={name}>
              <button
                type="button"
                className="chip"
                aria-label={t('shows.removeName', { name })}
                onClick={() => onChange(names.filter((n) => n !== name))}
              >
                {name} ×
              </button>
            </li>
          ))}
        </ul>
      )}
      {names.length < SHOW_LIMITS.names && (
        <SuggestInput
          label={label}
          value={text}
          maxLength={SHOW_LIMITS.name}
          fetch={(q) => suggestNames(client, SUGGEST_ROLE[role], q)}
          itemText={(name) => name}
          itemKey={(name) => name}
          onPick={add}
          onEnter={() => add(text)}
          onChange={setText}
          footer={
            text.trim() && (
              <button type="button" className="link" onClick={() => add(text)}>
                {t('shows.addName', { name: text.trim() })}
              </button>
            )
          }
        />
      )}
    </div>
  )
}

function PerformanceCard({
  index,
  performance,
  problems,
  removable,
  contactName,
  onEdit,
  onEditVenue,
  onRemove,
}: {
  index: number
  performance: PerformanceValues
  problems: PerformanceProblem[]
  removable: boolean
  contactName: string | null
  onEdit: (change: (p: PerformanceValues) => PerformanceValues) => void
  onEditVenue: (venue: VenueChoice) => void
  onRemove: () => void
}) {
  const { t } = useTranslation()
  const has = (problem: PerformanceProblem) => problems.includes(problem)
  const heading = t('shows.performanceNumber', { number: index + 1 })
  return (
    <div className="performance" role="group" aria-label={heading}>
      <div className="inline">
        <strong>{heading}</strong>
        {performance.fromDatatourisme && (
          <label className="choice">
            <input
              type="checkbox"
              checked
              onChange={() => onEdit((p) => ({ ...p, included: false }))}
            />
            <span>{t('shows.keepDate')}</span>
          </label>
        )}
        {removable && (
          <button type="button" className="link" onClick={onRemove}>
            {t('shows.removePerformance')}
          </button>
        )}
      </div>
      <VenueEditor
        venue={performance.venue}
        problems={problems}
        contactName={contactName}
        onChoose={(venue) => onEdit((p) => ({ ...p, venue }))}
        onEditVenue={onEditVenue}
      />
      <Field
        label={t('shows.hall')}
        value={performance.hall}
        maxLength={SHOW_LIMITS.text}
        onChange={(event) => onEdit((p) => ({ ...p, hall: event.target.value }))}
      />
      <Field
        label={t('shows.date')}
        type="date"
        value={performance.date}
        onChange={(event) => onEdit((p) => ({ ...p, date: event.target.value }))}
      />
      <div className="inline">
        <Field
          label={t('shows.startsAt')}
          type="time"
          value={performance.startsAt}
          error={has('timeNeedsDate') ? t('shows.problems.timeNeedsDate') : undefined}
          // Without a start, no end either.
          onChange={(event) => {
            const startsAt = event.target.value
            onEdit((p) => ({ ...p, startsAt, endsAt: startsAt ? p.endsAt : '' }))
          }}
        />
        {(performance.startsAt || performance.endsAt) && (
          <Field
            label={t('shows.endsAt')}
            type="time"
            value={performance.endsAt}
            error={has('endNeedsStart') ? t('shows.problems.endNeedsStart') : undefined}
            onChange={(event) => onEdit((p) => ({ ...p, endsAt: event.target.value }))}
          />
        )}
      </div>
    </div>
  )
}

/** OEU-17: a known venue picked by its name, or a new one typed here (in place, no dialog). */
function VenueEditor({
  venue,
  problems,
  contactName,
  onChoose,
  onEditVenue,
}: {
  venue: VenueChoice | null
  problems: PerformanceProblem[]
  contactName: string | null
  onChoose: (venue: VenueChoice | null) => void
  onEditVenue: (venue: VenueChoice) => void
}) {
  const { t } = useTranslation()
  const client = useApiClient()
  const [query, setQuery] = useState('')
  const has = (problem: PerformanceProblem) => problems.includes(problem)

  if (!venue) {
    return (
      <SuggestInput<Venue>
        label={`${t('shows.venue')} *`}
        value={query}
        maxLength={SHOW_LIMITS.text}
        error={has('venueMissing') ? t('shows.problems.venue') : undefined}
        fetch={(q) => searchVenues(client, q)}
        itemText={(found) => [found.name, found.city].filter(Boolean).join(', ')}
        itemKey={(found) => found.id}
        onPick={(found) => onChoose(knownVenue(found))}
        onChange={setQuery}
        footer={
          query.trim() && (
            <button type="button" className="link" onClick={() => onChoose(newVenue(query))}>
              {t('shows.newVenue', { name: query.trim() })}
            </button>
          )
        }
      />
    )
  }

  const edit = (patch: Partial<VenueChoice>) => onEditVenue({ ...venue, ...patch })
  return (
    <div className="venue">
      <div className="inline">
        <span>
          <small className="hint">{t('shows.venue')}</small>{' '}
          <span>{venueText(venue) || t('shows.newVenueUnnamed')}</span>
        </span>
        <button type="button" className="link" onClick={() => onChoose(null)}>
          {t('shows.changeVenue')}
        </button>
      </div>
      {!venue.known && (
        // A new venue: only the name is required (OEU-17).
        <div className="venue-fields">
          <Field
            label={`${t('shows.venueName')} *`}
            value={venue.name}
            maxLength={SHOW_LIMITS.text}
            error={has('venueName') ? t('shows.problems.venueName') : undefined}
            onChange={(event) => edit({ name: event.target.value })}
          />
          {/* DATAtourisme gives no venue name; its contact is often the venue. */}
          {!venue.name.trim() && contactName && (
            <button type="button" className="chip" onClick={() => edit({ name: contactName })}>
              {t('shows.useContact', { name: contactName })}
            </button>
          )}
          <Field
            label={t('shows.venueCity')}
            value={venue.city}
            maxLength={SHOW_LIMITS.text}
            onChange={(event) => edit({ city: event.target.value })}
          />
          <Field
            label={t('shows.venueAddress')}
            value={venue.street_address}
            maxLength={SHOW_LIMITS.address}
            onChange={(event) => edit({ street_address: event.target.value })}
          />
          <Field
            label={t('shows.venuePostalCode')}
            value={venue.postal_code}
            maxLength={SHOW_LIMITS.postalCode}
            error={has('venuePostalCode') ? t('shows.problems.postalCode') : undefined}
            onChange={(event) => edit({ postal_code: event.target.value })}
          />
          <Field
            label={t('shows.venueWebsite')}
            type="url"
            value={venue.website}
            maxLength={SHOW_LIMITS.url}
            error={has('venueWebsite') ? t('shows.problems.venueWebsite') : undefined}
            onChange={(event) => edit({ website: event.target.value })}
          />
        </div>
      )}
    </div>
  )
}
