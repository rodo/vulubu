import { useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { useAuthStatus } from '../auth/context'
import { useMe } from '../auth/useMe'
import { LANGUAGES, type Language } from '../i18n'

/**
 * #105: once logged in, the web app speaks the language of the account (`me.language`, also
 * the language of the server's e-mails), on every device. Before login, the browser's.
 */
export function useAccountLanguage(): void {
  const { i18n } = useTranslation()
  const status = useAuthStatus()
  const me = useMe(status === 'authenticated')
  const language = me.data?.language

  useEffect(() => {
    if (
      language &&
      (LANGUAGES as readonly string[]).includes(language) &&
      language !== i18n.language
    ) {
      void i18n.changeLanguage(language as Language)
    }
  }, [language, i18n])
}
