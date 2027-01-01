import { useRef, useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate, useParams } from 'react-router'
import { errorMessage } from '../../errors'
import { useApiClient } from '../../entries/context'
import { addPerformance } from '../../shows/api'
import {
  newPerformance,
  performanceProblems,
  type PerformanceValues,
  type VenueChoice,
} from '../../shows/form'
import { PerformanceCard } from '../../shows/ShowFields'
import { useOnline } from '../../useOnline'
import type { WorkDetail } from '../../social/api'
import { useShowWork } from './useShowWork'

/** OEU-18: a performance of a show already in the catalogue (another venue or date), online. */
export function AddPerformancePage() {
  const { id = '' } = useParams()
  const show = useShowWork(id)
  if (!show.work) return show.fallback
  return <AddPerformance work={show.work} back={show.back} done={show.done} />
}

function AddPerformance({
  work,
  back,
  done,
}: {
  work: WorkDetail
  back: string
  done: () => Promise<void>
}) {
  const { t } = useTranslation()
  const client = useApiClient()
  const online = useOnline()
  const navigate = useNavigate()
  // The id is chosen once: sent again after a lost answer, the same performance comes back.
  const [values, setValues] = useState<PerformanceValues>(newPerformance)
  const [checked, setChecked] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const [existed, setExisted] = useState(false)
  // A new venue already created by a save that failed: edited, it takes a new id.
  const created = useRef(new Set<string>())

  function editVenue(venue: VenueChoice) {
    const edited = created.current.has(venue.id) ? { ...venue, id: crypto.randomUUID() } : venue
    setValues((current) => ({ ...current, venue: edited }))
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    setChecked(true)
    setError(null)
    if (performanceProblems(values).length || !values.venue) return
    setBusy(true)
    try {
      const result = await addPerformance(client, work.id, values, (venueId) =>
        created.current.add(venueId),
      )
      await done()
      if (result.existed) {
        setExisted(true)
        setBusy(false)
      } else {
        navigate(back, { replace: true })
      }
    } catch (caught) {
      setError(caught)
      setBusy(false)
    }
  }

  const problems = checked
    ? [...performanceProblems(values), ...(values.venue ? [] : (['venueMissing'] as const))]
    : []

  return (
    <section className="show-form">
      <h1>{t('shows.add.title', { title: work.title })}</h1>
      <p className="hint">{t('shows.add.rule')}</p>
      <form className="entry-form" onSubmit={submit} noValidate>
        <PerformanceCard
          index={0}
          numbered={false}
          performance={values}
          problems={problems}
          removable={false}
          contactName={null}
          onEdit={(change) => setValues((current) => change(current))}
          onEditVenue={editVenue}
          onRemove={() => {}}
        />
        {problems.length > 0 && (
          <p className="form-error" role="alert">
            {t('shows.problems.summary')}
          </p>
        )}
        {existed && (
          <p className="hint" role="status">
            {t('shows.add.exists')}
          </p>
        )}
        {error !== null && (
          <p className="form-error" role="alert">
            {errorMessage(error, t)}
          </p>
        )}
        {!online && <p className="hint">{t('common.offlineWrites')}</p>}
        <div className="actions">
          <button type="submit" disabled={busy || !online || existed}>
            {t('shows.add.save')}
          </button>
          <button type="button" className="link" onClick={() => navigate(back)}>
            {existed ? t('common.back') : t('common.cancel')}
          </button>
        </div>
      </form>
    </section>
  )
}
