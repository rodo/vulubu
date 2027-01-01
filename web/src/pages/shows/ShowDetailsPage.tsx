import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate, useParams } from 'react-router'
import { ApiError } from '../../api/client'
import { Field } from '../../components/Field'
import { SuggestInput } from '../../components/SuggestInput'
import { useApiClient } from '../../entries/context'
import { errorMessage } from '../../errors'
import { fillShow, suggestNames, type ShowFill } from '../../shows/api'
import { credits, missingShowFields, showDetails } from '../../shows/display'
import { SHOW_LIMITS, type ShowRole } from '../../shows/form'
import { NameListField } from '../../shows/ShowFields'
import type { WorkDetail } from '../../social/api'
import { useOnline } from '../../useOnline'
import { useShowWork } from './useShowWork'

const WEB_URL = /^https?:\/\/\S+$/

/**
 * OEU-18: complete the empty fields of a show of my list (people of the kind, company, URL),
 * online. A filled field is shown, never edited: a wrong value is reported (SOC-8).
 */
export function ShowDetailsPage() {
  const { id = '' } = useParams()
  const show = useShowWork(id)
  if (!show.work) return show.fallback
  return <ShowDetails work={show.work} back={show.back} done={show.done} />
}

function ShowDetails({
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
  const details = showDetails(work)!
  // Fixed on opening: a field filled here stays in the form until it is sent.
  const [missing] = useState(() => missingShowFields(work))
  const [names, setNames] = useState<Partial<Record<ShowRole, string[]>>>({})
  const [company, setCompany] = useState('')
  const [url, setUrl] = useState('')
  const [checked, setChecked] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const badUrl = checked && !!url.trim() && !WEB_URL.test(url.trim())

  async function submit(event: FormEvent) {
    event.preventDefault()
    setChecked(true)
    setError(null)
    if (url.trim() && !WEB_URL.test(url.trim())) return
    const fill: ShowFill = { names: {} }
    for (const role of missing?.roles ?? []) {
      if (names[role]?.length) fill.names[role] = names[role]
    }
    if (missing?.company && company.trim()) fill.company = company.trim()
    if (missing?.url && url.trim()) fill.url = url.trim()
    if (!Object.keys(fill.names).length && !fill.company && !fill.url) return navigate(back)
    setBusy(true)
    try {
      await fillShow(client, work.id, fill)
      await done()
      navigate(back, { replace: true })
    } catch (caught) {
      setError(caught)
      setBusy(false)
    }
  }

  const serverText =
    error instanceof ApiError && error.status === 400
      ? (Object.values(error.fieldErrors)[0] ?? errorMessage(error, t))
      : error !== null
        ? errorMessage(error, t)
        : null
  const filled = credits(details)

  return (
    <section className="entry-edit show-form">
      <h1>{t('shows.complete.title', { title: work.title })}</h1>
      <p className="hint">{t('shows.complete.rule')}</p>
      {(filled.length > 0 || details.company || details.url) && (
        <dl className="entry-fields">
          {filled.map(([role, list]) => (
            <div key={role} className="pair">
              <dt>{t(`shows.roles.${role}`)}</dt>
              <dd>{list.join(', ')}</dd>
            </div>
          ))}
          {details.company && (
            <div className="pair">
              <dt>{t('shows.company')}</dt>
              <dd>{details.company}</dd>
            </div>
          )}
          {details.url && (
            <div className="pair">
              <dt>{t('shows.url')}</dt>
              <dd>{details.url}</dd>
            </div>
          )}
        </dl>
      )}
      {!missing ? (
        <p>{t('shows.complete.nothing')}</p>
      ) : (
        <form className="entry-form" onSubmit={submit} noValidate>
          {missing.roles.map((role) => (
            <NameListField
              key={role}
              role={role}
              names={names[role] ?? []}
              onChange={(list) => setNames((current) => ({ ...current, [role]: list }))}
            />
          ))}
          {missing.company && (
            <SuggestInput
              label={t('shows.company')}
              value={company}
              maxLength={SHOW_LIMITS.text}
              fetch={(q) => suggestNames(client, 'company', q)}
              itemText={(name) => name}
              itemKey={(name) => name}
              onPick={setCompany}
              onChange={setCompany}
            />
          )}
          {missing.url && (
            <Field
              label={t('shows.url')}
              type="url"
              value={url}
              maxLength={SHOW_LIMITS.url}
              error={badUrl ? t('shows.problems.url') : undefined}
              onChange={(event) => setUrl(event.target.value)}
            />
          )}
          {serverText && (
            <p className="form-error" role="alert">
              {serverText}
            </p>
          )}
          {!online && <p className="hint">{t('common.offlineWrites')}</p>}
          <div className="actions">
            <button type="submit" disabled={busy || !online}>
              {t('entry.form.save')}
            </button>
            <button type="button" className="link" onClick={() => navigate(back)}>
              {t('common.cancel')}
            </button>
          </div>
        </form>
      )}
    </section>
  )
}
