import { useState } from 'react'
import { useTranslation } from 'react-i18next'

/**
 * Shares a link to a page of the web app: the system share sheet where there is one (Web Share
 * API: iPhone, Android), otherwise the link is copied.
 */
export function ShareButton({ path, title }: { path: string; title: string }) {
  const { t } = useTranslation()
  const [copied, setCopied] = useState(false)
  const url = new URL(path, window.location.origin).toString()

  async function share() {
    if (typeof navigator.share === 'function') {
      try {
        await navigator.share({ title, url })
      } catch {
        // Closed by the user: nothing to do.
      }
      return
    }
    try {
      await navigator.clipboard.writeText(url)
      setCopied(true)
    } catch {
      window.prompt(t('social.share.copyPrompt'), url)
    }
  }

  return (
    <span className="share">
      <button type="button" className="link" onClick={() => void share()}>
        {t('social.share.button')}
      </button>
      {copied && (
        <small className="hint" role="status">
          {t('social.share.copied')}
        </small>
      )}
    </span>
  )
}
