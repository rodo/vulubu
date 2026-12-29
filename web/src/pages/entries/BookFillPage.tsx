import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useParams } from 'react-router'
import { ApiError } from '../../api/client'
import { Field, SelectField } from '../../components/Field'
import { useApiClient, useEntriesRepository } from '../../entries/context'
import { BOOK_KINDS, bookDetails, type BookKind, type Entry } from '../../entries/types'
import { errorMessage } from '../../errors'
import { useOnline } from '../../useOnline'
import { fillBook, type BookFill } from '../../works/api'
import { missingBookFields } from '../../works/fill'
import { manualServerErrors, MANUAL_LIMITS } from '../../works/manual'
import { useEntry } from './useEntry'

/** Screen 14: fill the empty publisher, collection or form of a book of my list. */
export function BookFillPage() {
  const { id } = useParams()
  const { t } = useTranslation()
  const { entry } = useEntry(id)
  if (entry === undefined) return <p role="status">{t('common.loading')}</p>
  if (entry === null || !bookDetails(entry.work)) {
    return (
      <section>
        <h1>{t('entry.notFound')}</h1>
        <Link to="/">{t('entry.backToList')}</Link>
      </section>
    )
  }
  return <BookFill entry={entry} />
}

function BookFill({ entry }: { entry: Entry }) {
  const { t } = useTranslation()
  const client = useApiClient()
  const repository = useEntriesRepository()
  const online = useOnline()
  const navigate = useNavigate()
  const book = bookDetails(entry.work)!
  // Fixed on opening: a field filled here stays in the form until it is sent.
  const [missing] = useState(() => missingBookFields(entry))
  const [values, setValues] = useState({ publisher: '', collection: '', kind: '' })
  const [error, setError] = useState<unknown>(null)
  const [busy, setBusy] = useState(false)
  const detail = `/entries/${entry.id}`

  async function submit(event: FormEvent) {
    event.preventDefault()
    const details: BookFill = {}
    if (missing.includes('publisher') && values.publisher.trim())
      details.publisher = values.publisher.trim()
    if (missing.includes('collection') && values.collection.trim())
      details.collection = values.collection.trim()
    if (missing.includes('kind') && values.kind) details.kind = values.kind as BookKind
    if (!Object.keys(details).length) return navigate(detail)
    setBusy(true)
    setError(null)
    try {
      const work = await fillBook(client, entry.work.id, details)
      await repository.updateWork(work)
      navigate(detail, { replace: true })
    } catch (caught) {
      setError(caught)
      setBusy(false)
    }
  }

  const fieldErrors =
    error instanceof ApiError
      ? manualServerErrors((error.body as { errors?: unknown } | null)?.errors)
      : {}

  return (
    <section className="entry-edit">
      <h1>{t('fill.title', { title: entry.work.title })}</h1>
      <p className="hint">{t('fill.hint')}</p>
      <dl className="entry-fields">
        {book.publisher && (
          <div className="pair">
            <dt>{t('manual.fields.publisher')}</dt>
            <dd>{book.publisher}</dd>
          </div>
        )}
        {book.collection && (
          <div className="pair">
            <dt>{t('manual.fields.collection')}</dt>
            <dd>{book.collection}</dd>
          </div>
        )}
        {book.kind && (
          <div className="pair">
            <dt>{t('manual.fields.kind')}</dt>
            <dd>{t(`bookKinds.${book.kind}`)}</dd>
          </div>
        )}
      </dl>
      <form className="entry-form" onSubmit={submit} noValidate>
        {missing.includes('publisher') && (
          <Field
            label={t('manual.fields.publisher')}
            value={values.publisher}
            maxLength={MANUAL_LIMITS.publisher}
            error={fieldErrors.publisher}
            onChange={(event) => setValues({ ...values, publisher: event.target.value })}
          />
        )}
        {missing.includes('collection') && (
          <Field
            label={t('manual.fields.collection')}
            value={values.collection}
            maxLength={MANUAL_LIMITS.collection}
            error={fieldErrors.collection}
            onChange={(event) => setValues({ ...values, collection: event.target.value })}
          />
        )}
        {missing.includes('kind') && (
          <SelectField
            label={t('manual.fields.kind')}
            value={values.kind}
            options={[
              ['', t('entry.form.notSet')],
              ...BOOK_KINDS.map((kind) => [kind, t(`bookKinds.${kind}`)] as [string, string]),
            ]}
            error={fieldErrors.kind}
            onChange={(kind) => setValues({ ...values, kind })}
          />
        )}
        {error !== null && Object.keys(fieldErrors).length === 0 && (
          <p className="form-error" role="alert">
            {errorMessage(error, t)}
          </p>
        )}
        {!online && <p className="hint">{t('common.offlineWrites')}</p>}
        <div className="actions">
          <button type="submit" disabled={busy || !online}>
            {t('entry.form.save')}
          </button>
          <button type="button" className="link" onClick={() => navigate(detail)}>
            {t('common.cancel')}
          </button>
        </div>
      </form>
    </section>
  )
}
