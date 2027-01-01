import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useId, useRef, useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { ApiError } from '../../api/client'
import { useSession } from '../../auth/context'
import { useMe } from '../../auth/useMe'
import { Avatar } from '../../components/Avatar'
import { Field } from '../../components/Field'
import { APP_COMMIT, APP_VERSION } from '../../config'
import { useApiClient } from '../../entries/context'
import type { Visibility } from '../../entries/types'
import { errorMessage } from '../../errors'
import { LANGUAGES, type Language } from '../../i18n'
import {
  deleteAccount,
  exportData,
  removeAvatar,
  saveFile,
  updateMe,
  uploadAvatar,
  type Me,
  type MePatch,
} from '../../profile/api'
import { fetchProfile } from '../../social/api'
import { Badge } from '../../social/Badge'
import { useFriendRequestCount } from '../../social/useFriendRequestCount'
import { SUPPORTED_WORK_TYPES } from '../../api/types'
import { moved, myTypesOf, orderedTypes, orderToSave, withShows } from '../../entries/myTypes'
import { useOnline } from '../../useOnline'

const VISIBILITIES: Visibility[] = ['private', 'friends', 'public']
const BIO_MAX = 500

/** CPT-4, CPT-6 (#105): my profile, my settings and my data; log out at the bottom. */
export function ProfilePage() {
  const { t } = useTranslation()
  const me = useMe()
  if (me.isPending) return <p role="status">{t('common.loading')}</p>
  if (me.isError) {
    return (
      <div className="banner" role="alert">
        <p>{errorMessage(me.error, t)}</p>
        <button type="button" className="link" onClick={() => void me.refetch()}>
          {t('common.retry')}
        </button>
      </div>
    )
  }
  return <Profile me={me.data} />
}

/** Saves a change of my profile and keeps every reader of `me` in step. */
function useSaveMe() {
  const client = useApiClient()
  const queries = useQueryClient()
  return async (patch: MePatch) => {
    const saved = await updateMe(client, patch)
    queries.setQueryData(['me'], saved)
    return saved
  }
}

function Profile({ me }: { me: Me }) {
  const { t } = useTranslation()
  return (
    <section className="profile">
      <h1 className="visually-hidden">{t('profile.title')}</h1>
      <AvatarEditor me={me} />
      <FollowLinks pseudo={me.pseudo} />
      <ProfileForm me={me} />
      <WorkTypesSetting me={me} />
      <VisibilitySetting me={me} />
      <LanguageSetting me={me} />
      <section className="settings-block">
        <h2>{t('profile.data.title')}</h2>
        <ExportButton />
        <DeleteAccount me={me} />
      </section>
      <AccountFooter />
    </section>
  )
}

/** The avatar: a photo from the library or the camera (iOS offers both), or none. */
function AvatarEditor({ me }: { me: Me }) {
  const { t, i18n } = useTranslation()
  const client = useApiClient()
  const queries = useQueryClient()
  const online = useOnline()
  const input = useRef<HTMLInputElement>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)

  async function apply(change: () => Promise<Me>) {
    setBusy(true)
    setError(null)
    try {
      queries.setQueryData(['me'], await change())
      await queries.invalidateQueries({ queryKey: ['profile', me.pseudo.toLowerCase()] })
    } catch (caught) {
      setError(caught)
    } finally {
      setBusy(false)
      if (input.current) input.current.value = ''
    }
  }

  return (
    <div className="user-head">
      <Avatar pseudo={me.pseudo} url={me.avatar_url} size={5} />
      <div>
        <p className="profile-pseudo">{me.pseudo}</p>
        <p className="hint">
          {t('social.user.joined', {
            date: new Date(me.date_joined).toLocaleDateString(i18n.language, {
              dateStyle: 'long',
            }),
          })}
        </p>
        <div className="inline">
          <input
            ref={input}
            type="file"
            accept="image/*"
            className="visually-hidden"
            tabIndex={-1}
            aria-hidden="true"
            onChange={(event) => {
              const file = event.target.files?.[0]
              if (file) void apply(() => uploadAvatar(client, file))
            }}
          />
          <button
            type="button"
            className="link"
            onClick={() => input.current?.click()}
            disabled={busy || !online}
          >
            {me.avatar_url ? t('profile.avatar.change') : t('profile.avatar.add')}
          </button>
          {me.avatar_url && (
            <button
              type="button"
              className="link"
              onClick={() => void apply(() => removeAvatar(client))}
              disabled={busy || !online}
            >
              {t('profile.avatar.remove')}
            </button>
          )}
        </div>
        {busy && <p role="status">{t('common.loading')}</p>}
        {error !== null && (
          <p className="form-error" role="alert">
            {error instanceof ApiError && error.fieldErrors.file
              ? error.fieldErrors.file
              : errorMessage(error, t)}
          </p>
        )}
      </div>
    </div>
  )
}

/**
 * The friend requests I received (with their badge), my friends, following and followers
 * (counts from my public profile), my blocked accounts.
 */
function FollowLinks({ pseudo }: { pseudo: string }) {
  const { t } = useTranslation()
  const client = useApiClient()
  const friendRequests = useFriendRequestCount()
  const profile = useQuery({
    queryKey: ['profile', pseudo.toLowerCase()],
    queryFn: () => fetchProfile(client, pseudo),
  })
  return (
    <nav className="profile-links" aria-label={t('profile.links')}>
      {/* SOC-11, screen 16. */}
      <Link to="/profile/friend-requests">
        {t('social.friendRequests.title')}
        <Badge count={friendRequests} label="friendRequests" />
      </Link>
      <Link to="/profile/friends">
        {profile.data
          ? t('social.user.friends', { count: profile.data.friends_count })
          : t('profile.lists.friends.title')}
      </Link>
      <Link to="/profile/following">
        {profile.data
          ? t('social.user.following', { count: profile.data.following_count })
          : t('profile.following')}
      </Link>
      <Link to="/profile/followers">
        {profile.data
          ? t('social.user.followers', { count: profile.data.followers_count })
          : t('profile.followers')}
      </Link>
      <Link to="/profile/blocked">{t('profile.blocked')}</Link>
      {/* FIC-8, screen 18. */}
      <Link to="/profile/lent-books">{t('loans.title')}</Link>
      {/* Issue #170. */}
      <Link to="/profile/borrowed-books">{t('borrowed.title')}</Link>
      <Link to={`/users/${encodeURIComponent(pseudo)}`}>{t('profile.publicPage')}</Link>
    </nav>
  )
}

function ProfileForm({ me }: { me: Me }) {
  const { t } = useTranslation()
  const online = useOnline()
  const save = useSaveMe()
  const bioId = useId()
  const [pseudo, setPseudo] = useState(me.pseudo)
  const [bio, setBio] = useState(me.bio ?? '')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const [saved, setSaved] = useState(false)
  const changed = pseudo.trim() !== me.pseudo || bio.trim() !== (me.bio ?? '')

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    setSaved(false)
    try {
      const result = await save({ pseudo: pseudo.trim(), bio: bio.trim() })
      setPseudo(result.pseudo)
      setBio(result.bio ?? '')
      setSaved(true)
    } catch (caught) {
      setError(caught)
    } finally {
      setBusy(false)
    }
  }

  const fields = error instanceof ApiError ? error.fieldErrors : {}
  const formError = error !== null && !fields.pseudo && !fields.bio
  return (
    <form className="settings-block" onSubmit={(event) => void submit(event)} noValidate>
      <h2>{t('profile.edit.title')}</h2>
      <Field
        label={t('auth.pseudo')}
        hint={t('auth.pseudoHint')}
        autoComplete="nickname"
        autoCapitalize="none"
        required
        value={pseudo}
        error={fields.pseudo}
        onChange={(event) => {
          setPseudo(event.target.value)
          setSaved(false)
        }}
      />
      <div className="field">
        <label htmlFor={bioId}>{t('profile.edit.bio')}</label>
        <textarea
          id={bioId}
          value={bio}
          maxLength={BIO_MAX}
          rows={3}
          aria-describedby={`${bioId}-hint`}
          aria-invalid={fields.bio ? true : undefined}
          onChange={(event) => {
            setBio(event.target.value)
            setSaved(false)
          }}
        />
        <small id={`${bioId}-hint`} className="hint">
          {t('profile.edit.bioHint', { count: BIO_MAX - bio.length })}
        </small>
        {fields.bio && <small className="field-error">{fields.bio}</small>}
      </div>
      {formError && (
        <p className="form-error" role="alert">
          {errorMessage(error, t)}
        </p>
      )}
      {saved && (
        <p className="hint" role="status">
          {t('profile.saved')}
        </p>
      )}
      <button type="submit" disabled={busy || !online || !changed || !pseudo.trim()}>
        {t('profile.edit.save')}
      </button>
    </form>
  )
}

/** A setting saved as soon as it changes (radio buttons, select). */
function useInstantSetting() {
  const save = useSaveMe()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const [saved, setSaved] = useState(false)
  async function apply(patch: MePatch) {
    setBusy(true)
    setError(null)
    setSaved(false)
    try {
      await save(patch)
      setSaved(true)
    } catch (caught) {
      setError(caught)
    } finally {
      setBusy(false)
    }
  }
  return { apply, busy, error, saved }
}

function SettingStatus({ error, saved }: { error: unknown; saved: boolean }) {
  const { t } = useTranslation()
  if (error !== null) {
    return (
      <p className="form-error" role="alert">
        {errorMessage(error, t)}
      </p>
    )
  }
  return saved ? (
    <p className="hint" role="status">
      {t('profile.saved')}
    </p>
  ) : null
}

/**
 * Issue #146: the kinds of works of my vulubu that this app knows; the last one stays on.
 * Shows keep their choice made on Android. Issue #166: listed in my order, which a drag handle
 * or "Move up" / "Move down" changes; a kind turned off keeps its place.
 */
function WorkTypesSetting({ me }: { me: Me }) {
  const { t } = useTranslation()
  const online = useOnline()
  const setting = useInstantSetting()
  const [dragged, setDragged] = useState<number | null>(null)
  // My choice as it is: none of these when I chose only shows (on Android), though the lists
  // then show every type.
  const mine = me.work_types
    ? SUPPORTED_WORK_TYPES.filter((type) => me.work_types?.includes(type))
    : myTypesOf(null)
  const order = orderedTypes(me.work_types_order)
  const disabled = setting.busy || !online

  function reorder(from: number, to: number) {
    if (from === to || to < 0 || to >= order.length) return
    void setting.apply({
      work_types_order: orderToSave(moved(order, from, to), me.work_types_order),
    })
  }

  return (
    <fieldset className="settings-block">
      <legend>{t('profile.workTypes.title')}</legend>
      <p className="hint">{t('profile.workTypes.hint')}</p>
      <p className="hint">{t('profile.workTypes.orderHint')}</p>
      <ol className="work-types-order" aria-label={t('profile.workTypes.order')}>
        {order.map((type, index) => {
          const on = mine.includes(type)
          const next = on ? mine.filter((value) => value !== type) : [...mine, type]
          const label = t(`entries.types.${type}`)
          return (
            <li
              key={type}
              className={dragged === index ? 'dragging' : undefined}
              draggable={!disabled}
              onDragStart={(event) => {
                setDragged(index)
                event.dataTransfer.effectAllowed = 'move'
              }}
              onDragOver={(event) => {
                if (dragged !== null) event.preventDefault()
              }}
              onDrop={(event) => {
                event.preventDefault()
                if (dragged !== null) reorder(dragged, index)
                setDragged(null)
              }}
              onDragEnd={() => setDragged(null)}
            >
              <span className="drag-handle" aria-hidden="true">
                ⠿
              </span>
              <label className="choice">
                <input
                  type="checkbox"
                  role="switch"
                  checked={on}
                  disabled={disabled || (on && mine.length === 1)}
                  onChange={() =>
                    void setting.apply({
                      work_types: withShows(
                        SUPPORTED_WORK_TYPES.filter((value) => next.includes(value)),
                        me.work_types,
                      ),
                    })
                  }
                />
                <span>{label}</span>
              </label>
              <button
                type="button"
                className="link"
                aria-label={t('profile.workTypes.moveUp', { type: label })}
                disabled={disabled || index === 0}
                onClick={() => reorder(index, index - 1)}
              >
                ↑
              </button>
              <button
                type="button"
                className="link"
                aria-label={t('profile.workTypes.moveDown', { type: label })}
                disabled={disabled || index === order.length - 1}
                onClick={() => reorder(index, index + 1)}
              >
                ↓
              </button>
            </li>
          )
        })}
      </ol>
      <SettingStatus error={setting.error} saved={setting.saved} />
    </fieldset>
  )
}

function VisibilitySetting({ me }: { me: Me }) {
  const { t } = useTranslation()
  const online = useOnline()
  const setting = useInstantSetting()
  const current = me.default_visibility ?? 'private'
  return (
    <fieldset className="settings-block">
      <legend>{t('profile.visibility.title')}</legend>
      <p className="hint">{t('profile.visibility.hint')}</p>
      {VISIBILITIES.map((value) => (
        <label key={value} className="choice">
          <input
            type="radio"
            name="default-visibility"
            value={value}
            checked={current === value}
            disabled={setting.busy || !online}
            onChange={() => void setting.apply({ default_visibility: value })}
          />
          <span>
            {t(`visibility.${value}`)}
            <small className="hint"> · {t(`visibility.hints.${value}`)}</small>
          </span>
        </label>
      ))}
      <SettingStatus error={setting.error} saved={setting.saved} />
    </fieldset>
  )
}

/** The language of the account: the web app on every device, and the server's e-mails. */
function LanguageSetting({ me }: { me: Me }) {
  const { t, i18n } = useTranslation()
  const online = useOnline()
  const setting = useInstantSetting()
  const id = useId()
  const current = (me.language ?? i18n.language) as Language
  return (
    <div className="settings-block field">
      <h2>
        <label htmlFor={id}>{t('profile.language.title')}</label>
      </h2>
      <select
        id={id}
        value={current}
        disabled={setting.busy || !online}
        aria-describedby={`${id}-hint`}
        onChange={(event) => void setting.apply({ language: event.target.value as Language })}
      >
        {LANGUAGES.map((code) => (
          <option key={code} value={code} lang={code}>
            {t(`languages.${code}`)}
          </option>
        ))}
      </select>
      <small id={`${id}-hint`} className="hint">
        {t('profile.language.hint')}
      </small>
      <SettingStatus error={setting.error} saved={setting.saved} />
    </div>
  )
}

/** CPT-6: the JSON file of all my data, downloaded with my token. */
function ExportButton() {
  const { t } = useTranslation()
  const client = useApiClient()
  const online = useOnline()
  const [busy, setBusy] = useState(false)
  const [done, setDone] = useState(false)
  const [error, setError] = useState<unknown>(null)

  async function download() {
    setBusy(true)
    setError(null)
    setDone(false)
    try {
      saveFile(await exportData(client), 'vulubu-export.json')
      setDone(true)
    } catch (caught) {
      setError(caught)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div>
      <button
        type="button"
        className="outline"
        onClick={() => void download()}
        disabled={busy || !online}
      >
        {busy ? t('common.loading') : t('profile.data.export')}
      </button>
      <p className="hint">{t('profile.data.exportHint')}</p>
      {done && (
        <p className="hint" role="status">
          {t('profile.data.exported')}
        </p>
      )}
      {error !== null && (
        <p className="form-error" role="alert">
          {errorMessage(error, t)}
        </p>
      )}
    </div>
  )
}

/** CPT-6: the password asked again, or the pseudo for an account created with Google. */
function DeleteAccount({ me }: { me: Me }) {
  const { t } = useTranslation()
  const client = useApiClient()
  const session = useSession()
  const online = useOnline()
  const [open, setOpen] = useState(false)
  const [value, setValue] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      await deleteAccount(client, me.has_password ? { password: value } : { pseudo: value.trim() })
      // Logged out: the cached entries and queries are cleared, the login page shows.
      await session.signOut()
    } catch (caught) {
      setError(caught)
      setBusy(false)
    }
  }

  if (!open) {
    return (
      <button type="button" className="secondary" onClick={() => setOpen(true)}>
        {t('profile.delete.button')}
      </button>
    )
  }
  const fields = error instanceof ApiError ? error.fieldErrors : {}
  const fieldError = me.has_password ? fields.password : fields.pseudo
  return (
    <form
      className="confirm danger-zone"
      aria-label={t('profile.delete.button')}
      onSubmit={(event) => void submit(event)}
      noValidate
    >
      <p>{t('profile.delete.warning')}</p>
      {me.has_password ? (
        <Field
          label={t('auth.password')}
          type="password"
          autoComplete="current-password"
          required
          value={value}
          error={fieldError}
          onChange={(event) => setValue(event.target.value)}
        />
      ) : (
        <Field
          label={t('profile.delete.typePseudo', { pseudo: me.pseudo })}
          autoCapitalize="none"
          autoComplete="off"
          required
          value={value}
          error={fieldError}
          onChange={(event) => setValue(event.target.value)}
        />
      )}
      {error !== null && !fieldError && (
        <p className="form-error" role="alert">
          {errorMessage(error, t)}
        </p>
      )}
      <div className="inline">
        <button type="submit" className="danger" disabled={busy || !online || !value.trim()}>
          {t('profile.delete.confirm')}
        </button>
        <button
          type="button"
          className="link"
          onClick={() => {
            setOpen(false)
            setValue('')
            setError(null)
          }}
        >
          {t('common.cancel')}
        </button>
      </div>
    </form>
  )
}

/** As on Android: log out, About and the version close the page. */
function AccountFooter() {
  const { t } = useTranslation()
  const session = useSession()
  const [leaving, setLeaving] = useState(false)

  async function signOut() {
    setLeaving(true)
    try {
      await session.signOut() // RequireAuth then shows the login page
    } finally {
      setLeaving(false)
    }
  }

  return (
    <footer className="account-footer">
      <button type="button" className="outline" onClick={() => void signOut()} disabled={leaving}>
        {t('nav.signOut')}
      </button>
      <Link to="/about">{t('nav.about')}</Link>
      <p className="hint">{t('about.version', { version: APP_VERSION, commit: APP_COMMIT })}</p>
    </footer>
  )
}
