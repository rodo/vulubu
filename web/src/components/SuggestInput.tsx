import { useEffect, useId, useState, type KeyboardEvent, type ReactNode } from 'react'

/** Waits for a pause in typing before asking the server (60 requests a minute at most). */
export const SUGGEST_DEBOUNCE_MS = 300

/**
 * A text field that proposes values from the server as one types (2 characters at least),
 * listed under it as buttons; on any error the list stays empty and the field is a free input
 * (OEU-16, OEU-17).
 */
export function SuggestInput<T>({
  label,
  value,
  onChange,
  fetch,
  itemText,
  itemKey,
  onPick,
  onEnter,
  error,
  hint,
  maxLength,
  footer,
}: {
  label: string
  value: string
  onChange: (value: string) => void
  fetch: (query: string) => Promise<T[]>
  itemText: (item: T) => string
  itemKey: (item: T) => string
  onPick: (item: T) => void
  /** Enter in the field, e.g. to add the name typed. */
  onEnter?: () => void
  error?: string
  hint?: string
  maxLength?: number
  footer?: ReactNode
}) {
  const id = useId()
  const [suggestions, setSuggestions] = useState<T[]>([])

  useEffect(() => {
    const query = value.trim()
    if (query.length < 2) return
    let live = true
    const timer = setTimeout(() => {
      void fetch(query).then((found) => {
        // The value already typed is not proposed again.
        if (live) {
          setSuggestions(
            found.filter((item) => itemText(item).toLowerCase() !== query.toLowerCase()),
          )
        }
      })
    }, SUGGEST_DEBOUNCE_MS)
    return () => {
      live = false
      clearTimeout(timer)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps -- fetch and itemText are stable enough
  }, [value])

  const shown = value.trim().length >= 2 ? suggestions : []
  const described = [hint && `${id}-hint`, error && `${id}-error`].filter(Boolean).join(' ')

  function keyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'Enter' && onEnter) {
      event.preventDefault()
      onEnter()
    }
  }

  return (
    <div className="field suggest">
      <label htmlFor={id}>{label}</label>
      <input
        id={id}
        value={value}
        autoComplete="off"
        maxLength={maxLength}
        aria-invalid={error ? true : undefined}
        aria-describedby={described || undefined}
        aria-controls={shown.length ? `${id}-list` : undefined}
        onChange={(event) => {
          onChange(event.target.value)
          setSuggestions([])
        }}
        onKeyDown={keyDown}
      />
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
      {shown.length > 0 && (
        <ul id={`${id}-list`} className="suggestions" aria-label={label}>
          {shown.map((item) => (
            <li key={itemKey(item)}>
              <button
                type="button"
                className="link"
                onClick={() => {
                  setSuggestions([])
                  onPick(item)
                }}
              >
                {itemText(item)}
              </button>
            </li>
          ))}
        </ul>
      )}
      {footer}
    </div>
  )
}
