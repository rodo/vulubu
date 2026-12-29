import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useLocation } from 'react-router'
import { api, ApiError, unwrap } from '../../api/client'
import { useSession } from '../../auth/context'
import { GoogleButton } from '../../auth/GoogleButton'
import { isApiError } from '../../auth/session'
import { Field } from '../../components/Field'
import { errorMessage } from '../../errors'

/** Screen 1 (specifications.md § 6.2): e-mail login and "Continue with Google". */
export function LoginPage() {
  const { t, i18n } = useTranslation()
  const session = useSession()
  const { search } = useLocation()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const [resent, setResent] = useState(false)
  // Google: a new account needs a pseudo, sent with the same ID token.
  const [googleToken, setGoogleToken] = useState<string | null>(null)

  async function run(action: () => Promise<unknown>) {
    setBusy(true)
    setError(null)
    try {
      await action()
      // Logged in: RequireAnonymous takes the user on to `next`.
    } catch (caught) {
      setError(caught)
    } finally {
      setBusy(false)
    }
  }

  function onSubmit(event: FormEvent) {
    event.preventDefault()
    setResent(false)
    void run(() => session.signIn(email.trim(), password))
  }

  function onGoogle(idToken: string) {
    void run(async () => {
      try {
        await session.signInWithGoogle(idToken, i18n.language)
      } catch (caught) {
        if (isApiError(caught, 'pseudo_required')) {
          setGoogleToken(idToken)
          return
        }
        throw caught
      }
    })
  }

  async function resend() {
    await run(async () => {
      unwrap(await api.POST('/auth/verify-email/resend/', { body: { email: email.trim() } }))
      setResent(true)
    })
  }

  if (googleToken) {
    return (
      <GooglePseudoForm
        busy={busy}
        error={error}
        onCancel={() => {
          setGoogleToken(null)
          setError(null)
        }}
        onSubmit={(pseudo) =>
          void run(() => session.signInWithGoogle(googleToken, i18n.language, pseudo))
        }
      />
    )
  }

  const notVerified = isApiError(error, 'email_not_verified')
  return (
    <section className="auth">
      <h1>{t('auth.login.title')}</h1>
      <GoogleButton onCredential={onGoogle} />
      <form onSubmit={onSubmit} noValidate>
        <Field
          label={t('auth.email')}
          type="email"
          autoComplete="username"
          inputMode="email"
          required
          value={email}
          onChange={(event) => setEmail(event.target.value)}
        />
        <Field
          label={t('auth.password')}
          type="password"
          autoComplete="current-password"
          required
          value={password}
          onChange={(event) => setPassword(event.target.value)}
        />
        {error !== null && (
          <p className="form-error" role="alert">
            {errorMessage(error, t)}
          </p>
        )}
        {notVerified && (
          <button type="button" className="link" onClick={resend} disabled={busy}>
            {t('auth.login.resend')}
          </button>
        )}
        {resent && <p role="status">{t('auth.login.resent')}</p>}
        <button type="submit" disabled={busy || !email || !password}>
          {t('auth.login.submit')}
        </button>
      </form>
      <p>
        <Link to={`/password-reset${search}`}>{t('auth.login.forgotten')}</Link>
      </p>
      <p>
        {t('auth.login.noAccount')} <Link to={`/signup${search}`}>{t('auth.login.signUp')}</Link>
      </p>
    </section>
  )
}

function GooglePseudoForm({
  busy,
  error,
  onSubmit,
  onCancel,
}: {
  busy: boolean
  error: unknown
  onSubmit: (pseudo: string) => void
  onCancel: () => void
}) {
  const { t } = useTranslation()
  const [pseudo, setPseudo] = useState('')
  const fieldError = error instanceof ApiError ? error.fieldErrors.pseudo : undefined
  return (
    <section className="auth">
      <h1>{t('auth.google.pseudoTitle')}</h1>
      <p>{t('auth.google.pseudoIntro')}</p>
      <form
        onSubmit={(event) => {
          event.preventDefault()
          onSubmit(pseudo.trim())
        }}
        noValidate
      >
        <Field
          label={t('auth.pseudo')}
          hint={t('auth.pseudoHint')}
          autoComplete="nickname"
          autoCapitalize="none"
          required
          value={pseudo}
          error={fieldError}
          onChange={(event) => setPseudo(event.target.value)}
        />
        {error !== null && !fieldError && (
          <p className="form-error" role="alert">
            {errorMessage(error, t)}
          </p>
        )}
        <button type="submit" disabled={busy || !pseudo.trim()}>
          {t('auth.google.createAccount')}
        </button>
        <button type="button" className="link" onClick={onCancel}>
          {t('common.cancel')}
        </button>
      </form>
    </section>
  )
}
