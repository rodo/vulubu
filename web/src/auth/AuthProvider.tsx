import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useMemo, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { api, setApiLanguage, setAuthHooks } from '../api/client'
import { SessionContext } from './context'
import { AuthSession } from './session'
import { clearDataCaches } from '../pwa/caches'

/** Owns the session and plugs it into the API client. */
export function AuthProvider({
  children,
  session: given,
}: {
  children: ReactNode
  session?: AuthSession
}) {
  const session = useMemo(() => given ?? new AuthSession(api), [given])
  const queryClient = useQueryClient()
  const { i18n } = useTranslation()

  // Plugged in during render, not in an effect: children's effects run before
  // their parent's, and a page's first query must already carry the token.
  setAuthHooks(session)
  useEffect(() => {
    setAuthHooks(session)
    return () => setAuthHooks(null)
  }, [session])

  useEffect(() => {
    setApiLanguage(i18n.language)
    const onChange = (language: string) => setApiLanguage(language)
    i18n.on('languageChanged', onChange)
    return () => i18n.off('languageChanged', onChange)
  }, [i18n])

  // Nothing cached for one account may be shown to the next one.
  useEffect(
    () =>
      session.subscribe(() => {
        if (session.getStatus() === 'anonymous') {
          queryClient.clear()
          void clearDataCaches()
        }
      }),
    [session, queryClient],
  )

  return <SessionContext.Provider value={session}>{children}</SessionContext.Provider>
}
