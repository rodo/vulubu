import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useLocation } from 'react-router'
import { api, ApiError, unwrap } from '../../api/client'
import { Field } from '../../components/Field'
import { errorMessage } from '../../errors'
import { LANGUAGES, type Language } from '../../i18n'

/** CPT-1: create an account; the server sends a verification link. */
export function SignUpPage() {
  const { t, i18n } = useTranslation()
  const { search } = useLocation()
  const [email, setEmail] = useState('')
  const [pseudo, setPseudo] = useState('')
  const [password, setPassword] = useState('')
  const [language, setLanguage] = useState<Language>(
    (LANGUAGES as readonly string[]).includes(i18n.language) ? (i18n.language as Language) : 'en',
  )
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const [done, setDone] = useState(false)

  async function onSubmit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      unwrap(
        await api.POST('/auth/register/', {
          body: { email: email.trim(), pseudo: pseudo.trim(), password, language },
        }),
      )
      setDone(true)
    } catch (caught) {
      setError(caught)
    } finally {
      setBusy(false)
    }
  }

  if (done) {
    return (
      <section className="auth">
        <h1>{t('auth.signUp.doneTitle')}</h1>
        <p role="status">{t('auth.signUp.done', { email: email.trim() })}</p>
        <Link to={`/login${search}`}>{t('auth.backToLogin')}</Link>
      </section>
    )
  }

  const fields = error instanceof ApiError ? error.fieldErrors : {}
  const formError = error !== null && Object.keys(fields).length === 0
  return (
    <section className="auth">
      <h1>{t('auth.signUp.title')}</h1>
      <form onSubmit={onSubmit} noValidate>
        <Field
          label={t('auth.email')}
          type="email"
          autoComplete="email"
          inputMode="email"
          required
          value={email}
          error={fields.email}
          onChange={(event) => setEmail(event.target.value)}
        />
        <Field
          label={t('auth.pseudo')}
          hint={t('auth.pseudoHint')}
          autoComplete="nickname"
          autoCapitalize="none"
          required
          value={pseudo}
          error={fields.pseudo}
          onChange={(event) => setPseudo(event.target.value)}
        />
        <Field
          label={t('auth.password')}
          type="password"
          autoComplete="new-password"
          required
          value={password}
          error={fields.password}
          onChange={(event) => setPassword(event.target.value)}
        />
        <div className="field">
          <label htmlFor="signup-language">{t('auth.signUp.language')}</label>
          <select
            id="signup-language"
            value={language}
            onChange={(event) => setLanguage(event.target.value as Language)}
          >
            {LANGUAGES.map((code) => (
              <option key={code} value={code}>
                {t(`languages.${code}`)}
              </option>
            ))}
          </select>
        </div>
        {formError && (
          <p className="form-error" role="alert">
            {errorMessage(error, t)}
          </p>
        )}
        <button type="submit" disabled={busy || !email || !pseudo || !password}>
          {t('auth.signUp.submit')}
        </button>
      </form>
      <p>
        {t('auth.signUp.haveAccount')} <Link to={`/login${search}`}>{t('auth.signUp.logIn')}</Link>
      </p>
    </section>
  )
}
