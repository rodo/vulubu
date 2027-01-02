import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { SelectField as Select } from '../components/Field'
import { formatDate, todayIso } from '../dates'
import { useApiClient } from '../entries/context'
import { errorMessage } from '../errors'
import { useOnline } from '../useOnline'
import { deleteViewing, putViewing, workViewings, type Viewing } from './api'
import { platformLabel, STREAMING_PLATFORMS, type StreamingPlatform } from './platforms'

const viewingsKey = (workId: string) => ['work-viewings', workId]

/** Issue #139: "Watched on…" and the latest viewing of each person I may see (SOC-13). */
export function ViewingsSection({ workId }: { workId: string }) {
  const { t, i18n } = useTranslation()
  const client = useApiClient()
  const queries = useQueryClient()
  const online = useOnline()
  const viewings = useQuery({
    queryKey: viewingsKey(workId),
    queryFn: () => workViewings(client, workId),
  })
  const [platform, setPlatform] = useState<StreamingPlatform | ''>('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  // Chosen once per viewing: sending again after a lost answer does not add a second one.
  const [nextId, setNextId] = useState(() => crypto.randomUUID())
  const other = t('viewings.other')

  async function run(action: () => Promise<void>) {
    setBusy(true)
    setError(null)
    try {
      await action()
      await queries.invalidateQueries({ queryKey: viewingsKey(workId) })
    } catch (caught) {
      setError(caught)
    } finally {
      setBusy(false)
    }
  }

  function add(event: FormEvent) {
    event.preventDefault()
    if (!platform) return
    void run(async () => {
      await putViewing(client, nextId, workId, platform)
      setNextId(crypto.randomUUID())
      setPlatform('')
    })
  }

  const date = (iso: string) => formatDate(todayIso(new Date(iso)), i18n.language)
  const line = (viewing: Viewing) =>
    [
      viewing.is_mine ? t('viewings.me') : viewing.author.pseudo,
      platformLabel(viewing.platform, other),
      date(viewing.created_at),
    ].join(' · ')

  return (
    <section className="entry-text-block viewings" aria-labelledby="viewings-title">
      <h2 id="viewings-title">{t('viewings.title')}</h2>
      <form className="inline" onSubmit={add}>
        <Select
          label={t('viewings.watchedOn')}
          value={platform}
          onChange={(value) => setPlatform(value as StreamingPlatform | '')}
          options={[
            ['', t('entry.form.notSet')],
            ...STREAMING_PLATFORMS.map((p) => [p, platformLabel(p, other)] as [string, string]),
          ]}
        />
        <button type="submit" disabled={!platform || busy || !online}>
          {t('viewings.add')}
        </button>
      </form>
      {error !== null && (
        <p className="form-error" role="alert">
          {errorMessage(error, t)}
        </p>
      )}
      {viewings.isPending && <p role="status">{t('common.loading')}</p>}
      {viewings.isError && <p className="form-error">{errorMessage(viewings.error, t)}</p>}
      {viewings.data?.length === 0 && <p>{t('viewings.empty')}</p>}
      {viewings.data && viewings.data.length > 0 && (
        <ul className="viewing-list">
          {viewings.data.map((viewing) => (
            <li key={viewing.id}>
              {viewing.is_mine ? (
                line(viewing)
              ) : (
                <>
                  <Link to={`/users/${encodeURIComponent(viewing.author.pseudo)}`}>
                    {viewing.author.pseudo}
                  </Link>
                  {line(viewing).slice(viewing.author.pseudo.length)}
                </>
              )}
              {viewing.is_mine && (
                <button
                  type="button"
                  className="outline"
                  onClick={() => void run(() => deleteViewing(client, viewing.id))}
                  disabled={busy || !online}
                >
                  {t('viewings.delete')}
                </button>
              )}
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
