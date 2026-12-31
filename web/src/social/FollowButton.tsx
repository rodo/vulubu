import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useApiClient } from '../entries/context'
import { errorMessage } from '../errors'
import { useOnline } from '../useOnline'
import { setFollowing } from './api'

/** SOC-1: follow or stop following; the feed and the profile are read again afterwards. */
export function FollowButton({ pseudo, following }: { pseudo: string; following: boolean }) {
  const { t } = useTranslation()
  const client = useApiClient()
  const queries = useQueryClient()
  const online = useOnline()
  const [state, setState] = useState(following)
  // A new reading (accepting a friend makes us follow each other) wins over the last tap here.
  const [lastRead, setLastRead] = useState(following)
  if (following !== lastRead) {
    setLastRead(following)
    setState(following)
  }
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)

  async function toggle() {
    setBusy(true)
    setError(null)
    try {
      await setFollowing(client, pseudo, !state)
      setState(!state)
      await Promise.all([
        queries.invalidateQueries({ queryKey: ['profile', pseudo.toLowerCase()] }),
        queries.invalidateQueries({ queryKey: ['feed'] }),
        queries.invalidateQueries({ queryKey: ['people'] }),
      ])
    } catch (caught) {
      setError(caught)
    } finally {
      setBusy(false)
    }
  }

  return (
    <span className="follow">
      <button
        type="button"
        className={state ? 'outline' : undefined}
        aria-pressed={state}
        onClick={() => void toggle()}
        disabled={busy || !online}
      >
        {state ? t('social.following') : t('social.follow')}
      </button>
      {error !== null && (
        <small className="field-error" role="alert">
          {errorMessage(error, t)}
        </small>
      )}
    </span>
  )
}
