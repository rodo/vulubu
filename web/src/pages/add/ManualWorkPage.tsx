import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Navigate, useNavigate, useSearchParams } from 'react-router'
import { ApiError } from '../../api/client'
import { Field, SelectField } from '../../components/Field'
import { useApiClient } from '../../entries/context'
import { BOOK_KINDS } from '../../entries/types'
import { errorMessage } from '../../errors'
import { useOnline } from '../../useOnline'
import { createManual } from '../../works/api'
import {
  emptyManual,
  MANUAL_LIMITS,
  manualFieldOf,
  manualServerErrors,
  toManualBody,
  validateManual,
  type ManualErrors,
  type ManualType,
  type ManualValues,
} from '../../works/manual'

const MANUAL_TYPES: readonly ManualType[] = ['book', 'film', 'series']

/** OEU-4: a work found nowhere, typed with the fields of its type, then its new entry. */
export function ManualWorkPage() {
  const [params] = useSearchParams()
  const type = params.get('type') as ManualType
  // A video is only added from its link (OEU-11); a show has its own form (#107).
  if (!MANUAL_TYPES.includes(type)) return <Navigate to="/add" replace />
  return (
    <ManualWorkForm
      type={type}
      initial={emptyManual({ title: params.get('title') ?? '', isbn: params.get('isbn') ?? '' })}
    />
  )
}

function ManualWorkForm({ type, initial }: { type: ManualType; initial: ManualValues }) {
  const { t } = useTranslation()
  const client = useApiClient()
  const online = useOnline()
  const navigate = useNavigate()
  const [values, setValues] = useState(initial)
  const [errors, setErrors] = useState<ManualErrors>({})
  const [serverError, setServerError] = useState<unknown>(null)
  const [busy, setBusy] = useState(false)

  function set<K extends keyof ManualValues>(name: K, value: ManualValues[K]) {
    setValues((current) => ({ ...current, [name]: value }))
    setErrors((current) => ({ ...current, [name]: undefined }))
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    const found = validateManual(type, values)
    setErrors(found)
    setServerError(null)
    if (Object.keys(found).length) return
    setBusy(true)
    try {
      const work = await createManual(client, toManualBody(type, values))
      navigate(`/entries/new?work=${work.id}`, { state: { work }, replace: true })
    } catch (caught) {
      setServerError(caught)
      setBusy(false)
    }
  }

  // Server messages on a field of the form go under it; the others above the button.
  const fromServer: Partial<Record<keyof ManualValues, string>> = {}
  const others: string[] = []
  if (serverError instanceof ApiError) {
    const body = serverError.body as { errors?: unknown } | null
    for (const [field, text] of Object.entries(manualServerErrors(body?.errors))) {
      const name = manualFieldOf(type, field)
      if (name) fromServer[name] = text
      else others.push(text)
    }
  }
  const message = (name: keyof ManualValues): string | undefined => {
    const code = errors[name]
    if (code === 'tooLong') {
      return t('manual.errors.tooLong', { max: MANUAL_LIMITS[name as keyof typeof MANUAL_LIMITS] })
    }
    if (code) return t(`manual.errors.${code}`)
    return fromServer[name]
  }
  const formError =
    serverError === null
      ? null
      : others.length
        ? others.join(' ')
        : Object.keys(fromServer).length
          ? null
          : errorMessage(serverError, t)

  return (
    <section className="manual-work">
      <h1>{t(`manual.title.${type}`)}</h1>
      <p className="hint">{t('manual.requiredHint')}</p>
      <form className="entry-form" onSubmit={submit} noValidate>
        <Field
          label={`${t('manual.fields.title')} *`}
          value={values.title}
          required
          maxLength={MANUAL_LIMITS.title}
          error={message('title')}
          onChange={(event) => set('title', event.target.value)}
        />
        <Field
          label={t('manual.fields.original_title')}
          value={values.original_title}
          maxLength={MANUAL_LIMITS.original_title}
          error={message('original_title')}
          onChange={(event) => set('original_title', event.target.value)}
        />
        <Field
          label={t(`manual.fields.people.${type}`)}
          hint={t('manual.peopleHint')}
          value={values.people}
          error={message('people')}
          onChange={(event) => set('people', event.target.value)}
        />
        <Field
          label={t(type === 'series' ? 'manual.fields.firstYear' : 'manual.fields.year')}
          value={values.year}
          inputMode="numeric"
          maxLength={4}
          error={message('year')}
          onChange={(event) => set('year', event.target.value.replace(/\D/g, ''))}
        />
        {type === 'book' && (
          <>
            <Field
              label={t('manual.fields.isbn')}
              value={values.isbn}
              inputMode="numeric"
              error={message('isbn')}
              onChange={(event) => set('isbn', event.target.value)}
            />
            <Field
              label={t('manual.fields.publisher')}
              value={values.publisher}
              maxLength={MANUAL_LIMITS.publisher}
              error={message('publisher')}
              onChange={(event) => set('publisher', event.target.value)}
            />
            <Field
              label={t('manual.fields.collection')}
              value={values.collection}
              maxLength={MANUAL_LIMITS.collection}
              error={message('collection')}
              onChange={(event) => set('collection', event.target.value)}
            />
            <SelectField
              label={t('manual.fields.kind')}
              value={values.kind}
              options={[
                ['', t('entry.form.notSet')],
                ...BOOK_KINDS.map((kind) => [kind, t(`bookKinds.${kind}`)] as [string, string]),
              ]}
              error={message('kind')}
              onChange={(value) => set('kind', value as ManualValues['kind'])}
            />
          </>
        )}
        <Field
          label={t(`manual.fields.number.${type}`)}
          value={values.number}
          inputMode="numeric"
          maxLength={5}
          error={message('number')}
          onChange={(event) => set('number', event.target.value.replace(/\D/g, ''))}
        />

        {formError && (
          <p className="form-error" role="alert">
            {formError}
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
