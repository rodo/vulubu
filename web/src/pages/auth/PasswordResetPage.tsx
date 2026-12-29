import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useLocation } from 'react-router'
import { api, unwrap } from '../../api/client'
import { Field } from '../../components/Field'
import { errorMessage } from '../../errors'

/** CPT-3: the server e-mails a link to its own reset page (`/accounts/reset/…`). */
export function PasswordResetPage() {
  const { t } = useTranslation()
  const { search } = useLocation()
  const [email, setEmail] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const [sent, setSent] = useState(false)

  async function onSubmit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      unwrap(await api.POST('/auth/password/reset/', { body: { email: email.trim() } }))
      setSent(true)
    } catch (caught) {
      setError(caught)
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="auth">
      <h1>{t('auth.reset.title')}</h1>
      {sent ? (
        // Same answer whether the account exists or not (the server never says).
        <p role="status">{t('auth.reset.sent', { email: email.trim() })}</p>
      ) : (
        <form onSubmit={onSubmit} noValidate>
          <p>{t('auth.reset.intro')}</p>
          <Field
            label={t('auth.email')}
            type="email"
            autoComplete="email"
            inputMode="email"
            required
            value={email}
            onChange={(event) => setEmail(event.target.value)}
          />
          {error !== null && (
            <p className="form-error" role="alert">
              {errorMessage(error, t)}
            </p>
          )}
          <button type="submit" disabled={busy || !email}>
            {t('auth.reset.submit')}
          </button>
        </form>
      )}
      <Link to={`/login${search}`}>{t('auth.backToLogin')}</Link>
    </section>
  )
}
