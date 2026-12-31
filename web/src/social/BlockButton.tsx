import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useApiClient } from '../entries/context'
import { errorMessage } from '../errors'
import { useOnline } from '../useOnline'
import { setBlocked } from './moderation'

/**
 * SOC-8: block an account, after a confirmation (it ends the follows both ways and hides
 * their recommendations), or unblock it.
 */
export function BlockButton({
  pseudo,
  blocked,
  onDone,
}: {
  pseudo: string
  blocked: boolean
  onDone?: () => void
}) {
  const { t } = useTranslation()
  const client = useApiClient()
  const queries = useQueryClient()
  const online = useOnline()
  const [confirming, setConfirming] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)

  async function apply(block: boolean) {
    setBusy(true)
    setError(null)
    try {
      await setBlocked(client, pseudo, block)
      setConfirming(false)
      await Promise.all([
        queries.invalidateQueries({ queryKey: ['profile', pseudo.toLowerCase()] }),
        queries.invalidateQueries({ queryKey: ['feed'] }),
        queries.invalidateQueries({ queryKey: ['recommendations'] }),
        // SOC-11: it also ends the friendship and the friend requests between us.
        queries.invalidateQueries({ queryKey: ['friend-requests'] }),
        queries.invalidateQueries({ queryKey: ['people-list'] }),
      ])
      onDone?.()
    } catch (caught) {
      setError(caught)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="block">
      {blocked ? (
        <button
          type="button"
          className="outline"
          onClick={() => void apply(false)}
          disabled={busy || !online}
        >
          {t('social.block.unblock')}
        </button>
      ) : confirming ? (
        <div className="confirm" role="group" aria-label={t('social.block.title', { pseudo })}>
          <p>{t('social.block.confirm', { pseudo })}</p>
          <div className="inline">
            <button
              type="button"
              className="danger"
              onClick={() => void apply(true)}
              disabled={busy || !online}
            >
              {t('social.block.button')}
            </button>
            <button type="button" className="link" onClick={() => setConfirming(false)}>
              {t('common.cancel')}
            </button>
          </div>
        </div>
      ) : (
        <button type="button" className="link" onClick={() => setConfirming(true)}>
          {t('social.block.title', { pseudo })}
        </button>
      )}
      {error !== null && (
        <p className="form-error" role="alert">
          {errorMessage(error, t)}
        </p>
      )}
    </div>
  )
}
