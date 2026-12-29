import { useId } from 'react'
import { useTranslation } from 'react-i18next'

export type RatingKind = 'objective' | 'personal'

const SYMBOLS: Record<RatingKind, { full: string; empty: string }> = {
  objective: { full: '★', empty: '☆' },
  personal: { full: '♥', empty: '♡' },
}

/** Read mode: a row of 5 stars (objective) or hearts (personal); hidden when not rated. */
export function RatingDisplay({
  kind,
  value,
}: {
  kind: RatingKind
  value: number | null | undefined
}) {
  const { t } = useTranslation()
  if (value === null || value === undefined) return null
  const label = t(`rating.${kind}.value`, { value })
  return (
    <span className={`rating ${kind}`} role="img" aria-label={label} title={label}>
      {[1, 2, 3, 4, 5].map((i) => (
        <span key={i} aria-hidden="true">
          {i <= value ? SYMBOLS[kind].full : SYMBOLS[kind].empty}
        </span>
      ))}
    </span>
  )
}

/**
 * Input (specifications.md § 3.5): a new entry starts not rated; touching a symbol gives
 * the rating, touching the first one again goes back to 0, "clear" goes back to not rated.
 */
export function RatingInput({
  kind,
  value,
  onChange,
  disabled,
}: {
  kind: RatingKind
  value: number | null
  onChange: (value: number | null) => void
  disabled?: boolean
}) {
  const { t } = useTranslation()
  const id = useId()
  return (
    <fieldset className={`rating-input ${kind}`} aria-describedby={`${id}-hint`}>
      <legend>{t(`rating.${kind}.label`)}</legend>
      <div className="rating-row">
        {[1, 2, 3, 4, 5].map((i) => (
          <button
            key={i}
            type="button"
            className={value === null ? 'symbol unrated' : 'symbol'}
            aria-label={t(`rating.${kind}.give`, { value: i })}
            aria-pressed={value !== null && i <= value}
            disabled={disabled}
            onClick={() => onChange(i === 1 && value === 1 ? 0 : i)}
          >
            {value !== null && i <= value ? SYMBOLS[kind].full : SYMBOLS[kind].empty}
          </button>
        ))}
        <output className="rating-value" aria-live="polite">
          {value === null ? t('rating.notRated') : t(`rating.${kind}.value`, { value })}
        </output>
        {value !== null && (
          <button type="button" className="link" onClick={() => onChange(null)} disabled={disabled}>
            {t('rating.clear')}
          </button>
        )}
      </div>
      <small id={`${id}-hint`} className="hint">
        {t(`rating.${kind}.hint`)}
      </small>
    </fieldset>
  )
}
