import { useId, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Described, Field } from '../components/Field'
import { SuggestInput } from '../components/SuggestInput'
import { useApiClient } from '../entries/context'
import { searchVenues, suggestNames } from './api'
import {
  knownVenue,
  newVenue,
  SHOW_LIMITS,
  SUGGEST_ROLE,
  type PerformanceProblem,
  type PerformanceValues,
  type ShowRole,
  type Venue,
  type VenueChoice,
  venueText,
} from './form'

/* The fields of screen 15 also used to add a performance and to complete a show (OEU-18). */

export function TextArea({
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
export function NameListField({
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

export function PerformanceCard({
  index,
  numbered = true,
  performance,
  problems,
  removable,
  contactName,
  onEdit,
  onEditVenue,
  onRemove,
}: {
  index: number
  /** False for the only performance of a form (OEU-18): no "Performance 1" heading. */
  numbered?: boolean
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
  const heading = numbered
    ? t('shows.performanceNumber', { number: index + 1 })
    : t('entry.fields.performance')
  return (
    <div className="performance" role="group" aria-label={heading}>
      <div className="inline">
        {numbered && <strong>{heading}</strong>}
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
export function VenueEditor({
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
