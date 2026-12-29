import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useParams } from 'react-router'
import { Artwork } from '../../components/Artwork'
import { useEntriesRepository } from '../../entries/context'
import { toWrite, valuesOf } from '../../entries/form'
import { useEntry } from './useEntry'
import { EntryForm } from './EntryForm'

/** FIC-2: edit one of my entries (PUT entries/{id}/, online only). */
export function EntryEditPage() {
  const { id } = useParams()
  const { t } = useTranslation()
  const navigate = useNavigate()
  const repository = useEntriesRepository()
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
  const detail = `/entries/${entry.id}`
  return (
    <section className="entry-edit">
      <div className="entry-edit-head">
        <Artwork work={entry.work} small />
        <h1>{t('entry.form.title', { title: entry.work.title })}</h1>
      </div>
      <EntryForm
        work={entry.work}
        initial={valuesOf(entry)}
        submitLabel={t('entry.form.save')}
        onSubmit={async (values) => {
          await repository.save(entry.id, toWrite(values, entry.work, entry))
          navigate(detail, { replace: true })
        }}
        onCancel={() => navigate(detail)}
      />
    </section>
  )
}
