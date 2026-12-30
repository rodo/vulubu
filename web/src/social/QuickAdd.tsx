import { useId, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { useMe } from '../auth/useMe'
import { useEntriesRepository, useMyEntries } from '../entries/context'
import { statusLabel } from '../entries/labels'
import type { Work } from '../entries/types'
import { errorMessage } from '../errors'
import { useOnline } from '../useOnline'
import { myEntryFor, quickAddBody, type QuickStatus } from './quickAdd'

/**
 * SOC-9: add a work seen elsewhere to my list in one gesture. `split` (feed, user pages): "+ to
 * read / to watch" and a menu with "read / seen"; `buttons` (work page header): both shown.
 * With an entry on the work already: "In your list: <status>", which opens it (decision 24).
 */
export function QuickAdd({ work, variant }: { work: Work; variant: 'split' | 'buttons' }) {
  const { t } = useTranslation()
  const repository = useEntriesRepository()
  const { entries } = useMyEntries()
  const me = useMe()
  const online = useOnline()
  const menuId = useId()
  const [open, setOpen] = useState(false)
  const [busy, setBusy] = useState(false)
  const [added, setAdded] = useState<string | null>(null)
  const [error, setError] = useState<unknown>(null)
  const mine = myEntryFor(entries, work.id)

  async function add(status: QuickStatus) {
    setOpen(false)
    setBusy(true)
    setError(null)
    const id = crypto.randomUUID()
    try {
      const visibility = me.data?.default_visibility ?? 'private'
      await repository.save(id, quickAddBody(work, status, visibility))
      setAdded(id)
    } catch (caught) {
      setError(caught)
    } finally {
      setBusy(false)
    }
  }

  if (mine) {
    return (
      <div className="quick-add">
        <Link to={`/entries/${mine.id}`} className="in-list">
          {t('social.inList', { status: statusLabel(t, mine.status ?? 'planned', work.type) })}
        </Link>
        {added === mine.id && (
          <p className="hint" role="status">
            {t('social.added', { title: work.title })}{' '}
            <Link to={`/entries/${mine.id}/edit`}>{t('entry.edit')}</Link>
          </p>
        )}
      </div>
    )
  }

  const disabled = busy || !online || me.isPending
  const planned = t('social.addAs', { status: statusLabel(t, 'planned', work.type) })
  const finished = t('social.addAs', { status: statusLabel(t, 'finished', work.type) })
  return (
    <div className="quick-add">
      {variant === 'buttons' ? (
        <div className="inline">
          <button type="button" onClick={() => void add('planned')} disabled={disabled}>
            {planned}
          </button>
          <button
            type="button"
            className="outline"
            onClick={() => void add('finished')}
            disabled={disabled}
          >
            {finished}
          </button>
        </div>
      ) : (
        <div
          className="split-button"
          onKeyDown={(event) => {
            if (event.key === 'Escape') setOpen(false)
          }}
          onBlur={(event) => {
            if (!event.currentTarget.contains(event.relatedTarget)) setOpen(false)
          }}
        >
          <button type="button" onClick={() => void add('planned')} disabled={disabled}>
            {planned}
          </button>
          <button
            type="button"
            aria-label={t('social.moreChoices')}
            aria-haspopup="menu"
            aria-expanded={open}
            aria-controls={menuId}
            onClick={() => setOpen(!open)}
            disabled={disabled}
          >
            ▾
          </button>
          {open && (
            <ul id={menuId} role="menu" className="split-menu">
              <li role="none">
                <button type="button" role="menuitem" onClick={() => void add('finished')}>
                  {finished}
                </button>
              </li>
            </ul>
          )}
        </div>
      )}
      {error !== null && (
        <p className="form-error" role="alert">
          {errorMessage(error, t)}
        </p>
      )}
    </div>
  )
}
