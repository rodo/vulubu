import { useRef } from 'react'
import { useTranslation } from 'react-i18next'
import { onlyType, toggleType, type EntryQuery } from '../../entries/query'
import type { SupportedWorkType } from '../../api/types'
import type { WorkType } from '../../entries/types'

const LONG_PRESS_MS = 500

const ICONS: Partial<Record<WorkType, string>> = {
  book: '📚',
  film: '🎬',
  series: '📺',
  video: '▶️',
  show: '🎭',
}

/**
 * Issue #96: one two-state button per type, in place of the tabs (same rules as the Android
 * app's TypeToggles). Pressed: filled; released: outlined, with the same icon and label, the state
 * exposed by `aria-pressed`. A click toggles, never releasing the last pressed type; a long press
 * keeps this type alone, or presses them all again. One line, scrolled on a narrow screen.
 */
export function TypeToggles({
  query,
  types,
  onChange,
}: {
  query: EntryQuery
  /** Issue #146: the kinds of works of my vulubu. */
  types: readonly SupportedWorkType[]
  onChange: (patch: Partial<EntryQuery>) => void
}) {
  const { t } = useTranslation()
  const timer = useRef<number | null>(null)
  const longPressed = useRef(false)

  function cancel() {
    if (timer.current !== null) window.clearTimeout(timer.current)
    timer.current = null
  }

  function startPress(type: WorkType) {
    longPressed.current = false
    cancel()
    timer.current = window.setTimeout(() => {
      longPressed.current = true
      timer.current = null
      const next = onlyType(query, type)
      onChange({ types: next.types, bookKind: next.bookKind })
    }, LONG_PRESS_MS)
  }

  function click(type: WorkType) {
    cancel()
    if (longPressed.current) {
      longPressed.current = false // the long press already acted
      return
    }
    const next = toggleType(query, type)
    if (next !== query) onChange({ types: next.types, bookKind: next.bookKind })
  }

  // Nothing to choose with a single kind of work.
  if (types.length < 2) return null
  return (
    <div className="type-toggles" role="group" aria-label={t('entries.typeFilter')}>
      {types.map((type) => {
        const pressed = query.types.includes(type)
        return (
          <button
            key={type}
            type="button"
            className={pressed ? 'type-toggle' : 'type-toggle outline'}
            aria-pressed={pressed}
            aria-description={t('entries.typeOnly')}
            title={t('entries.typeOnly')}
            onPointerDown={() => startPress(type)}
            onPointerUp={cancel}
            onPointerLeave={cancel}
            onPointerCancel={cancel}
            onContextMenu={(event) => event.preventDefault()}
            onClick={() => click(type)}
          >
            <span aria-hidden="true">{ICONS[type]}</span> {t(`entries.types.${type}`)}
          </button>
        )
      })}
    </div>
  )
}
