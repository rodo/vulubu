import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { GOOGLE_CLIENT_ID } from '../config'

const GIS_SRC = 'https://accounts.google.com/gsi/client'
let loading: Promise<void> | null = null

/** Loads Google Identity Services once (allowed by the CSP, docs/web-hosting.md § 5). */
function loadGoogleIdentity(): Promise<void> {
  if (window.google?.accounts?.id) return Promise.resolve()
  loading ??= new Promise<void>((resolve, reject) => {
    const script = document.createElement('script')
    script.src = GIS_SRC
    script.async = true
    script.onload = () => resolve()
    script.onerror = () => {
      loading = null
      reject(new Error('Google Identity Services could not be loaded'))
    }
    document.head.appendChild(script)
  })
  return loading
}

/** "Continue with Google": gives the Google ID token to `onCredential`.
 *  Hidden when the web app was built without VITE_GOOGLE_CLIENT_ID. */
export function GoogleButton({
  onCredential,
  clientId = GOOGLE_CLIENT_ID,
}: {
  onCredential: (idToken: string) => void
  clientId?: string | null
}) {
  const { t, i18n } = useTranslation()
  const container = useRef<HTMLDivElement>(null)
  const callback = useRef(onCredential)
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    callback.current = onCredential
  }, [onCredential])

  useEffect(() => {
    if (!clientId) return
    let cancelled = false
    loadGoogleIdentity().then(
      () => {
        const id = window.google?.accounts.id
        if (cancelled || !id || !container.current) return
        id.initialize({
          client_id: clientId,
          callback: (response) => callback.current(response.credential),
          use_fedcm_for_button: true,
        })
        id.renderButton(container.current, {
          type: 'standard',
          theme: 'outline',
          size: 'large',
          text: 'continue_with',
          shape: 'pill',
          locale: i18n.language,
          width: 280,
        })
      },
      () => !cancelled && setFailed(true),
    )
    return () => {
      cancelled = true
    }
  }, [clientId, i18n.language])

  if (!clientId) return null
  if (failed) return <p className="hint">{t('auth.google.unavailable')}</p>
  return <div ref={container} className="google-button" data-testid="google-button" />
}
