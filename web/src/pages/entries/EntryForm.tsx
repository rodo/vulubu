import { useId, useMemo, useState, type FormEvent, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../api/client'
import { RatingInput } from '../../components/Ratings'
import { TagsInput } from '../../components/TagsInput'
import { todayIso } from '../../dates'
import { useEntriesState } from '../../entries/context'
import { LIMITS, validate, type EntryFormValues, type FormErrors } from '../../entries/form'
import { statusLabel } from '../../entries/labels'
import { tagsOf } from '../../entries/query'
import {
  BOOK_FORMATS,
  LANGUAGE_VERSIONS,
  mediaOf,
  seriesDetails,
  STATUSES,
  VISIBILITIES,
  type Work,
} from '../../entries/types'
import { errorMessage } from '../../errors'
import { useOnline } from '../../useOnline'

/** The entry form (FIC-1 to 7), for editing now and for creating with #103. */
export function EntryForm({
  work,
  initial,
  submitLabel,
  onSubmit,
  onCancel,
}: {
  work: Work
  initial: EntryFormValues
  submitLabel: string
  onSubmit: (values: EntryFormValues) => Promise<void>
  onCancel: () => void
}) {
  const { t, i18n } = useTranslation()
  const online = useOnline()
  const { entries } = useEntriesState()
  const [values, setValues] = useState(initial)
  const [errors, setErrors] = useState<FormErrors>({})
  const [serverError, setServerError] = useState<unknown>(null)
  const [busy, setBusy] = useState(false)
  const suggestions = useMemo(() => tagsOf(entries ?? [], i18n.language), [entries, i18n.language])
  const seasonCount = seriesDetails(work)?.season_count ?? null
  const media = mediaOf(work.type)

  function set<K extends keyof EntryFormValues>(name: K, value: EntryFormValues[K]) {
    setValues((current) => ({
      ...current,
      [name]: value,
      // A work still to read or watch has no end date.
      ...(name === 'status' && value === 'planned' ? { finished_on: '' } : {}),
    }))
    setErrors((current) => ({ ...current, [name]: undefined }))
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    const found = validate(values)
    setErrors(found)
    setServerError(null)
    if (Object.keys(found).length) return
    setBusy(true)
    try {
      await onSubmit(values)
    } catch (caught) {
      setServerError(caught)
      setBusy(false)
    }
  }

  const fromServer = serverError instanceof ApiError ? serverError.fieldErrors : {}
  const message = (name: keyof EntryFormValues): string | undefined => {
    const code = errors[name]
    if (code === 'future') return t('entry.form.errors.future')
    if (code === 'tooLong')
      return t('entry.form.errors.tooLong', { max: LIMITS[name as keyof typeof LIMITS] })
    return fromServer[name]
  }
  const known = new Set(Object.keys(values))
  const otherServerErrors = Object.entries(fromServer).filter(([name]) => !known.has(name))
  const showFormError =
    serverError !== null && (Object.keys(fromServer).length === 0 || otherServerErrors.length > 0)

  return (
    <form className="entry-form" onSubmit={submit} noValidate>
      <Select
        label={t('entry.fields.status')}
        value={values.status}
        onChange={(value) => set('status', value as EntryFormValues['status'])}
        options={STATUSES.map((status) => [status, statusLabel(t, status, work.type)])}
        error={message('status')}
      />
      {values.status !== 'planned' && (
        <DateField
          label={t('entry.fields.finished_on')}
          value={values.finished_on}
          onChange={(value) => set('finished_on', value)}
          error={message('finished_on')}
        />
      )}
      <RatingInput
        kind="objective"
        value={values.rating_objective}
        onChange={(value) => set('rating_objective', value)}
      />
      <RatingInput
        kind="personal"
        value={values.rating_personal}
        onChange={(value) => set('rating_personal', value)}
      />

      {work.type === 'book' && (
        <Select
          label={t('entry.fields.book_format')}
          value={values.book_format}
          onChange={(value) => set('book_format', value as EntryFormValues['book_format'])}
          options={[
            ['', t('entry.form.notSet')],
            ...BOOK_FORMATS.map((v) => [v, t(`bookFormats.${v}`)] as [string, string]),
          ]}
          error={message('book_format')}
        />
      )}
      {media.length > 0 && (
        <>
          <Select
            label={t('entry.fields.medium')}
            value={values.medium}
            onChange={(value) => set('medium', value as EntryFormValues['medium'])}
            options={[
              ['', t('entry.form.notSet')],
              ...media.map((v) => [v, t(`media.${v}`)] as [string, string]),
            ]}
            error={message('medium')}
          />
          <Select
            label={t('entry.fields.language_version')}
            value={values.language_version}
            onChange={(value) =>
              set('language_version', value as EntryFormValues['language_version'])
            }
            options={[
              ['', t('entry.form.notSet')],
              ...LANGUAGE_VERSIONS.map((v) => [v, t(`languageVersions.${v}`)] as [string, string]),
            ]}
            error={message('language_version')}
          />
        </>
      )}
      {work.type === 'series' && (
        <Seasons
          count={seasonCount}
          value={values.seasons_watched}
          onChange={(value) => set('seasons_watched', value)}
          error={message('seasons_watched')}
        />
      )}

      <TextArea
        label={t('entry.fields.review')}
        hint={t('entry.reviewPrivate')}
        value={values.review}
        max={LIMITS.review}
        onChange={(value) => set('review', value)}
        error={message('review')}
      />
      <TextArea
        label={t('entry.fields.shared_note')}
        hint={t('entry.form.sharedNoteHint')}
        value={values.shared_note}
        max={LIMITS.shared_note}
        onChange={(value) => set('shared_note', value)}
        error={message('shared_note')}
      />
      <TextArea
        label={t('entry.fields.quote')}
        value={values.quote}
        max={LIMITS.quote}
        rows={2}
        onChange={(value) => set('quote', value)}
        error={message('quote')}
      />
      <TagsInput
        value={values.tags}
        onChange={(value) => set('tags', value)}
        suggestions={suggestions}
        error={message('tags')}
      />
      <Select
        label={t('entry.fields.visibility')}
        hint={t(`visibility.hints.${values.visibility}`)}
        value={values.visibility}
        onChange={(value) => set('visibility', value as EntryFormValues['visibility'])}
        options={VISIBILITIES.map((v) => [v, t(`visibility.${v}`)])}
        error={message('visibility')}
      />

      {showFormError && (
        <p className="form-error" role="alert">
          {otherServerErrors.length
            ? otherServerErrors.map(([, text]) => text).join(' ')
            : errorMessage(serverError, t)}
        </p>
      )}
      {!online && <p className="hint">{t('common.offlineWrites')}</p>}
      <div className="actions">
        <button type="submit" disabled={busy || !online}>
          {submitLabel}
        </button>
        <button type="button" className="link" onClick={onCancel}>
          {t('common.cancel')}
        </button>
      </div>
    </form>
  )
}

function Described({
  id,
  label,
  hint,
  error,
  children,
}: {
  id: string
  label: string
  hint?: string
  error?: string
  children: ReactNode
}) {
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      {children}
      {hint && (
        <small id={`${id}-hint`} className="hint">
          {hint}
        </small>
      )}
      {error && (
        <small id={`${id}-error`} className="field-error">
          {error}
        </small>
      )}
    </div>
  )
}

function describedBy(id: string, hint?: string, error?: string): string | undefined {
  return [hint && `${id}-hint`, error && `${id}-error`].filter(Boolean).join(' ') || undefined
}

function Select({
  label,
  hint,
  value,
  options,
  onChange,
  error,
}: {
  label: string
  hint?: string
  value: string
  options: [string, string][]
  onChange: (value: string) => void
  error?: string
}) {
  const id = useId()
  return (
    <Described id={id} label={label} hint={hint} error={error}>
      <select
        id={id}
        value={value}
        aria-invalid={error ? true : undefined}
        aria-describedby={describedBy(id, hint, error)}
        onChange={(event) => onChange(event.target.value)}
      >
        {options.map(([option, text]) => (
          <option key={option} value={option}>
            {text}
          </option>
        ))}
      </select>
    </Described>
  )
}

function DateField({
  label,
  value,
  onChange,
  error,
}: {
  label: string
  value: string
  onChange: (value: string) => void
  error?: string
}) {
  const { t } = useTranslation()
  const id = useId()
  return (
    <Described id={id} label={label} hint={t('entry.form.dateHint')} error={error}>
      <div className="inline">
        <input
          id={id}
          type="date"
          value={value}
          max={todayIso()}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy(id, 'hint', error)}
          onChange={(event) => onChange(event.target.value)}
        />
        {value ? (
          <button type="button" className="link" onClick={() => onChange('')}>
            {t('entry.form.clearDate')}
          </button>
        ) : (
          <button type="button" className="link" onClick={() => onChange(todayIso())}>
            {t('entry.form.today')}
          </button>
        )}
      </div>
    </Described>
  )
}

function TextArea({
  label,
  hint,
  value,
  max,
  rows = 4,
  onChange,
  error,
}: {
  label: string
  hint?: string
  value: string
  max: number
  rows?: number
  onChange: (value: string) => void
  error?: string
}) {
  const id = useId()
  return (
    <Described id={id} label={label} hint={hint} error={error}>
      <textarea
        id={id}
        value={value}
        rows={rows}
        maxLength={max}
        aria-invalid={error ? true : undefined}
        aria-describedby={describedBy(id, hint, error)}
        onChange={(event) => onChange(event.target.value)}
      />
    </Described>
  )
}

/** FIC-7: the seasons watched; none ticked = the whole series. */
function Seasons({
  count,
  value,
  onChange,
  error,
}: {
  count: number | null
  value: number[]
  onChange: (value: number[]) => void
  error?: string
}) {
  const { t } = useTranslation()
  const id = useId()
  const [text, setText] = useState(value.join(', '))
  if (!count || count > 50) {
    // Number of seasons unknown: typed as "1, 2, 3".
    return (
      <Described
        id={id}
        label={t('entry.fields.seasons_watched')}
        hint={t('entry.form.seasonsHint')}
        error={error}
      >
        <input
          id={id}
          inputMode="numeric"
          value={text}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy(id, 'hint', error)}
          onChange={(event) => {
            setText(event.target.value)
            onChange(
              event.target.value
                .split(/[\s,;]+/)
                .map(Number)
                .filter((n) => Number.isInteger(n) && n > 0),
            )
          }}
        />
      </Described>
    )
  }
  return (
    <fieldset className="seasons" aria-describedby={`${id}-hint`}>
      <legend>{t('entry.fields.seasons_watched')}</legend>
      <div className="season-boxes">
        {Array.from({ length: count }, (_, i) => i + 1).map((season) => (
          <label key={season} className="season">
            <input
              type="checkbox"
              checked={value.includes(season)}
              onChange={(event) =>
                onChange(
                  event.target.checked ? [...value, season] : value.filter((s) => s !== season),
                )
              }
            />
            {season}
          </label>
        ))}
      </div>
      <small id={`${id}-hint`} className="hint">
        {t('entry.form.seasonsAll')}
      </small>
      {error && <small className="field-error">{error}</small>}
    </fieldset>
  )
}
