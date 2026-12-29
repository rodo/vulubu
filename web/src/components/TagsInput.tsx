import { useId, useState, type KeyboardEvent } from 'react'
import { useTranslation } from 'react-i18next'

function normalize(label: string): string {
  return label.split(/\s+/).filter(Boolean).join(' ')
}

/** Free labels (FIC tags): Enter or a comma adds one, × removes it; one spelling per label. */
export function TagsInput({
  value,
  onChange,
  suggestions = [],
  error,
}: {
  value: string[]
  onChange: (tags: string[]) => void
  suggestions?: string[]
  error?: string
}) {
  const { t } = useTranslation()
  const id = useId()
  const [draft, setDraft] = useState('')

  function add(raw: string) {
    const label = normalize(raw)
    if (label && !value.some((tag) => tag.toLowerCase() === label.toLowerCase())) {
      onChange([...value, label])
    }
    setDraft('')
  }

  function onKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'Enter' || event.key === ',') {
      event.preventDefault()
      add(draft)
    } else if (event.key === 'Backspace' && !draft && value.length) {
      onChange(value.slice(0, -1))
    }
  }

  return (
    <div className="field">
      <label htmlFor={id}>{t('entry.fields.tags')}</label>
      {value.length > 0 && (
        <ul className="tags editable">
          {value.map((tag) => (
            <li key={tag}>
              {tag}
              <button
                type="button"
                aria-label={t('entry.form.removeTag', { tag })}
                onClick={() => onChange(value.filter((item) => item !== tag))}
              >
                ×
              </button>
            </li>
          ))}
        </ul>
      )}
      <input
        id={id}
        list={`${id}-suggestions`}
        value={draft}
        autoCapitalize="none"
        enterKeyHint="done"
        aria-describedby={`${id}-hint${error ? ` ${id}-error` : ''}`}
        aria-invalid={error ? true : undefined}
        onChange={(event) => {
          const text = event.target.value
          if (text.endsWith(',')) add(text.slice(0, -1))
          else setDraft(text)
        }}
        onKeyDown={onKeyDown}
        onBlur={() => draft && add(draft)}
      />
      <datalist id={`${id}-suggestions`}>
        {suggestions
          .filter((tag) => !value.includes(tag))
          .map((tag) => (
            <option key={tag} value={tag} />
          ))}
      </datalist>
      <small id={`${id}-hint`} className="hint">
        {t('entry.form.tagsHint')}
      </small>
      {error && (
        <small id={`${id}-error`} className="field-error">
          {error}
        </small>
      )}
    </div>
  )
}
