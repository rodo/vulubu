import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router'
import { useMe } from '../../auth/useMe'
import { Artwork } from '../../components/Artwork'
import { useApiClient, useEntriesRepository } from '../../entries/context'
import { newEntryValues, toWrite } from '../../entries/form'
import type { Work } from '../../entries/types'
import { errorMessage } from '../../errors'
import { fetchWork } from '../../works/api'
import { EntryForm } from '../entries/EntryForm'

/** FIC-1: a new entry on a work picked or typed on the add screen. */
export function NewEntryPage() {
  const { t } = useTranslation()
  const client = useApiClient()
  const [params] = useSearchParams()
  const workId = params.get('work')
  const given = (useLocation().state as { work?: Work } | null)?.work
  const work = useQuery({
    queryKey: ['work', workId],
    queryFn: () => fetchWork(client, workId!),
    enabled: workId !== null,
    // The work just created or picked comes with the navigation: no second request.
    initialData: given && given.id === workId ? given : undefined,
    staleTime: 60_000,
  })
  const me = useMe()

  if (workId === null) {
    return (
      <section>
        <h1>{t('entry.notFound')}</h1>
        <Link to="/add">{t('add.title')}</Link>
      </section>
    )
  }
  if (work.isError) {
    return (
      <section>
        <p className="form-error" role="alert">
          {errorMessage(work.error, t)}
        </p>
        <Link to="/add">{t('add.title')}</Link>
      </section>
    )
  }
  // Without my profile, the new entry is private, the server's default.
  if (work.isPending || me.isPending) return <p role="status">{t('common.loading')}</p>
  return <NewEntry work={work.data} visibility={me.data?.default_visibility ?? 'private'} />
}

function NewEntry({
  work,
  visibility,
}: {
  work: Work
  visibility: NonNullable<Parameters<typeof newEntryValues>[0]>
}) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const repository = useEntriesRepository()
  // Chosen once: sending again after a lost answer does not create a second entry.
  const [id] = useState(() => crypto.randomUUID())
  return (
    <section className="entry-edit">
      <div className="entry-edit-head">
        <Artwork work={work} small />
        <div>
          <h1>{t('entry.form.newTitle', { title: work.title })}</h1>
          {work.people.length > 0 && <p className="hint">{work.people.join(', ')}</p>}
        </div>
      </div>
      <EntryForm
        work={work}
        initial={newEntryValues(visibility)}
        submitLabel={t('entry.form.create')}
        onSubmit={async (values) => {
          await repository.save(id, toWrite(values, work))
          navigate(`/entries/${id}`, { replace: true })
        }}
        onCancel={() => navigate(-1)}
      />
    </section>
  )
}
