import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import {
  type BeforeInstallPromptEvent,
  isAndroid,
  isIosSafari,
  isStandalone,
  PLAY_STORE_URL,
  rememberDismissal,
  wasDismissedRecently,
} from './install'

/** The invitation to install (docs/pwa.md § 8): iOS has no install prompt, so a
 * banner explains Share → Add to Home Screen; Chrome offers its own prompt.
 * Dismissed, it stays away for 30 days. */
export function InstallBanner() {
  const { t } = useTranslation()
  const [hidden, setHidden] = useState(() => isStandalone() || wasDismissedRecently())
  const [prompt, setPrompt] = useState<BeforeInstallPromptEvent | null>(null)

  useEffect(() => {
    const onPrompt = (event: Event) => {
      event.preventDefault() // shown from our banner, not Chrome's mini bar
      setPrompt(event as BeforeInstallPromptEvent)
    }
    const onInstalled = () => setHidden(true)
    window.addEventListener('beforeinstallprompt', onPrompt)
    window.addEventListener('appinstalled', onInstalled)
    return () => {
      window.removeEventListener('beforeinstallprompt', onPrompt)
      window.removeEventListener('appinstalled', onInstalled)
    }
  }, [])

  const ios = isIosSafari()
  if (hidden || (!ios && !prompt)) return null

  const dismiss = () => {
    rememberDismissal()
    setHidden(true)
  }

  const install = async () => {
    if (!prompt) return
    await prompt.prompt()
    const { outcome } = await prompt.userChoice
    setPrompt(null)
    if (outcome === 'dismissed') dismiss()
  }

  return (
    <aside className="banner install-banner" aria-label={t('pwa.install.label')}>
      {ios ? (
        <p>
          {t('pwa.install.ios')} <span className="hint">{t('pwa.install.iosLogin')}</span>
        </p>
      ) : (
        <>
          <p>{t('pwa.install.text')}</p>
          <button type="button" className="primary" onClick={() => void install()}>
            {t('pwa.install.button')}
          </button>
          {isAndroid() && (
            <a href={PLAY_STORE_URL} target="_blank" rel="noopener noreferrer">
              {t('pwa.install.playStore')}
            </a>
          )}
        </>
      )}
      <button type="button" className="link" onClick={dismiss}>
        {t('pwa.install.dismiss')}
      </button>
    </aside>
  )
}
