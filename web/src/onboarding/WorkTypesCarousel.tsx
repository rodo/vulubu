import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router'
import { SUPPORTED_WORK_TYPES, type SupportedWorkType } from '../api/types'
import { useApiClient } from '../entries/context'
import { withShows } from '../entries/myTypes'
import { errorMessage } from '../errors'
import { updateMe } from '../profile/api'

type Card = SupportedWorkType | 'broccoli'

const GLYPHS: Record<Card, string> = {
  book: '📚',
  film: '🎬',
  series: '📺',
  video: '▶️',
  broccoli: '🥦',
}

/** The broccoli sits in the middle: after 2 of the 4 types of the web app. */
const CARDS: Card[] = [...SUPPORTED_WORK_TYPES]
CARDS.splice(Math.ceil(SUPPORTED_WORK_TYPES.length / 2), 0, 'broccoli')

/**
 * Issue #146, screen 17: until I choose, one card per kind of work ("Do you want to see books in
 * your vulubu?") answered Yes or No, with a broccoli in the middle that changes nothing. The
 * "Yes" become my kinds of works (shows stay enabled, #107); all "No" starts again; "Skip" keeps
 * them all. Then my entries.
 */
export function WorkTypesCarousel() {
  const { t } = useTranslation()
  const client = useApiClient()
  const queries = useQueryClient()
  const navigate = useNavigate()
  const [index, setIndex] = useState(0)
  const [chosen, setChosen] = useState<SupportedWorkType[]>([])
  const [wink, setWink] = useState<boolean | null>(null)
  const [restarted, setRestarted] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const [busy, setBusy] = useState(false)
  const heading = useRef<HTMLHeadingElement>(null)
  const card = CARDS[index] ?? 'broccoli'

  // Each new card is announced: the focus moves to its question.
  useEffect(() => heading.current?.focus(), [index, wink])

  async function save(types: readonly SupportedWorkType[]) {
    setBusy(true)
    setError(null)
    try {
      const saved = await updateMe(client, { work_types: withShows(types, null) })
      queries.setQueryData(['me'], saved)
      await navigate('/')
    } catch (caught) {
      setError(caught)
      setBusy(false)
    }
  }

  function next(yes: boolean) {
    const kinds = card !== 'broccoli' && yes ? [...chosen, card] : chosen
    if (index < CARDS.length - 1) {
      setChosen(kinds)
      setIndex(index + 1)
      return
    }
    if (kinds.length === 0) {
      // At least one kind of work: start again, saying why.
      setRestarted(true)
      setChosen([])
      setWink(null)
      setIndex(0)
      return
    }
    void save(SUPPORTED_WORK_TYPES.filter((type) => kinds.includes(type)))
  }

  const question =
    card !== 'broccoli'
      ? t(`onboarding.types.${card}`)
      : wink === null
        ? t('onboarding.broccoli.question')
        : t(wink ? 'onboarding.broccoli.yes' : 'onboarding.broccoli.no')

  return (
    <section className="carousel" aria-labelledby="carousel-question">
      <div className="carousel-head">
        <p className="hint">{t('onboarding.step', { index: index + 1, count: CARDS.length })}</p>
        <button
          type="button"
          className="link"
          onClick={() => void save(SUPPORTED_WORK_TYPES)}
          disabled={busy}
        >
          {t('onboarding.skip')}
        </button>
      </div>
      {restarted && (
        <p className="form-error" role="alert">
          {t('onboarding.none')}
        </p>
      )}
      <div className="carousel-card">
        <span className="carousel-glyph" aria-hidden="true">
          {GLYPHS[card]}
        </span>
        <h1 id="carousel-question" ref={heading} tabIndex={-1}>
          {question}
        </h1>
      </div>
      <div className="inline carousel-answers">
        {card === 'broccoli' && wink !== null ? (
          <button type="button" onClick={() => next(false)}>
            {t('onboarding.next')}
          </button>
        ) : (
          <>
            <button
              type="button"
              className="outline"
              disabled={busy}
              onClick={() => (card === 'broccoli' ? setWink(false) : next(false))}
            >
              {t('onboarding.no')}
            </button>
            <button
              type="button"
              disabled={busy}
              onClick={() => (card === 'broccoli' ? setWink(true) : next(true))}
            >
              {t('onboarding.yes')}
            </button>
          </>
        )}
      </div>
      {error !== null && (
        <p className="form-error" role="alert">
          {errorMessage(error, t)}
        </p>
      )}
    </section>
  )
}
