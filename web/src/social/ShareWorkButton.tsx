import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useApiClient } from '../entries/context'
import type { Entry } from '../entries/types'
import { useOnline } from '../useOnline'
import { createShareLink } from './api'
import { shareMessage, shareText } from './shareMessage'

/**
 * SOC-12 (issue #126): shares a work outside vulubu — the system share sheet where there is one
 * (Web Share API), otherwise the message is copied. Any status; the review and tags never go.
 */
export function ShareWorkButton({ entry }: { entry: Entry }) {
  const { t } = useTranslation()
  const client = useApiClient()
  const online = useOnline()
  const [busy, setBusy] = useState(false)
  const [hint, setHint] = useState<string | null>(null)

  async function share() {
    setBusy(true)
    setHint(null)
    const url = online ? await createShareLink(client, entry.id) : null
    const text = shareText(shareMessage(entry.work, t), url)
    const noLink = url === null ? t('social.shareWork.noLink') : null
    try {
      if (typeof navigator.share === 'function') {
        try {
          await navigator.share({ text })
          setHint(noLink)
        } catch {
          // Closed by the user: nothing to do.
        }
        return
      }
      try {
        await navigator.clipboard.writeText(text)
        setHint([t('social.shareWork.copied'), noLink].filter(Boolean).join(' '))
      } catch {
        window.prompt(t('social.shareWork.copyPrompt'), text)
      }
    } finally {
      setBusy(false)
    }
  }

  return (
    <span className="share">
      <button type="button" className="outline" onClick={() => void share()} disabled={busy}>
        {typeof navigator.share === 'function'
          ? t('social.shareWork.button')
          : t('social.shareWork.copy')}
      </button>
      {hint && (
        <small className="hint" role="status">
          {hint}
        </small>
      )}
    </span>
  )
}
