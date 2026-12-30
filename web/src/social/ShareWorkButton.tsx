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
  // Safari opens the share sheet only right after a tap: when it refused it because the link took
  // a network round trip, the text waits here for a second tap.
  // Neither sheet nor clipboard nor prompt (webview, sandboxed frame): the text shown to copy by hand.
  const [manual, setManual] = useState<string | null>(null)
  const [ready, setReady] = useState<{ text: string; noLink: string | null } | null>(null)

  async function copy(text: string, noLink: string | null) {
    try {
      await navigator.clipboard.writeText(text)
      setHint([t('social.shareWork.copied'), noLink].filter(Boolean).join(' '))
    } catch {
      // null when cancelled, or when the context shows no dialog at all: show the text in the page.
      if (window.prompt(t('social.shareWork.copyPrompt'), text) === null) setManual(text)
    }
  }

  /** `afterRoundTrip`: the sheet is asked for after the network call, not straight from a tap. */
  async function send(text: string, noLink: string | null, afterRoundTrip: boolean) {
    try {
      await navigator.share({ text })
      setReady(null)
      setHint(noLink)
    } catch (error) {
      const refused = error instanceof DOMException && error.name === 'NotAllowedError'
      if (refused && afterRoundTrip) {
        setReady({ text, noLink })
      } else if (refused) {
        // Refused even straight from a tap (permissions policy of a frame or webview): copy.
        setReady(null)
        await copy(text, noLink)
      } else {
        setReady(null) // closed by the user: nothing to do
      }
    }
  }

  async function share() {
    setBusy(true)
    setHint(null)
    setManual(null)
    const url = online ? await createShareLink(client, entry.id) : null
    const text = shareText(shareMessage(entry.work, t), url)
    const noLink = url === null ? t('social.shareWork.noLink') : null
    try {
      if (typeof navigator.share === 'function') {
        await send(text, noLink, true)
        return
      }
      await copy(text, noLink)
    } finally {
      setBusy(false)
    }
  }

  return (
    <span className="share">
      {ready ? (
        <button
          type="button"
          className="outline"
          onClick={() => void send(ready.text, ready.noLink, false)}
        >
          {t('social.shareWork.send')}
        </button>
      ) : (
        <button type="button" className="outline" onClick={() => void share()} disabled={busy}>
          {typeof navigator.share === 'function'
            ? t('social.shareWork.button')
            : t('social.shareWork.copy')}
        </button>
      )}
      {manual !== null && (
        <label className="share-manual">
          {t('social.shareWork.copyPrompt')}
          <textarea readOnly value={manual} rows={3} onFocus={(event) => event.target.select()} />
        </label>
      )}
      {hint && (
        <small className="hint" role="status">
          {hint}
        </small>
      )}
    </span>
  )
}
