import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useId, useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useParams } from 'react-router'
import { Avatar } from '../../components/Avatar'
import { useApiClient } from '../../entries/context'
import { errorMessage } from '../../errors'
import { useOnline } from '../../useOnline'
import { fetchWorkDetail } from '../../social/api'
import { fetchFriends, recommend } from '../../social/moderation'

const MESSAGE_MAX = 280

/**
 * SOC-10, screen 12: recommend a work to mutual follows. Those with this work already pending
 * from me are greyed out; the sender never learns the answer.
 */
export function RecommendPage() {
  const { id = '' } = useParams()
  const { t } = useTranslation()
  const client = useApiClient()
  const queries = useQueryClient()
  const online = useOnline()
  const messageId = useId()
  const counterId = useId()
  const work = useQuery({
    queryKey: ['work-detail', id],
    queryFn: () => fetchWorkDetail(client, id),
  })
  const friends = useQuery({
    queryKey: ['friends', id],
    queryFn: () => fetchFriends(client, id),
    staleTime: 0,
  })
  const [chosen, setChosen] = useState<string[]>([])
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const [sent, setSent] = useState<number | null>(null)

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      setSent(await recommend(client, id, chosen, message.trim()))
      setChosen([])
      setMessage('')
      await queries.invalidateQueries({ queryKey: ['friends', id] })
    } catch (caught) {
      setError(caught)
    } finally {
      setBusy(false)
    }
  }

  const title = work.data?.title ?? ''
  const loadError = work.error ?? friends.error
  return (
    <section className="recommend">
      <h1>{title ? t('social.recommend.titleOf', { title }) : t('social.recommend.title')}</h1>
      {work.data && <Link to={`/works/${id}`}>{t('social.work.open')}</Link>}
      {(work.isPending || friends.isPending) && !loadError && (
        <p role="status">{t('common.loading')}</p>
      )}
      {loadError && (
        <p className="form-error" role="alert">
          {errorMessage(loadError, t)}
        </p>
      )}
      {sent !== null && (
        <p className="banner" role="status">
          {t('social.recommend.sent', { count: sent })}
        </p>
      )}
      {friends.data &&
        (friends.data.length === 0 ? (
          <p className="empty">{t('social.recommend.noFriends')}</p>
        ) : (
          <form onSubmit={(event) => void submit(event)}>
            <fieldset>
              <legend>{t('social.recommend.to')}</legend>
              <ul className="people-list">
                {friends.data.map((friend) => (
                  <li key={friend.pseudo}>
                    <label className="choice person-choice">
                      <input
                        type="checkbox"
                        checked={chosen.includes(friend.pseudo)}
                        disabled={friend.already_recommended}
                        onChange={(event) =>
                          setChosen(
                            event.target.checked
                              ? [...chosen, friend.pseudo]
                              : chosen.filter((pseudo) => pseudo !== friend.pseudo),
                          )
                        }
                      />
                      <Avatar pseudo={friend.pseudo} url={friend.avatar_url} size={2} />
                      <span>
                        {friend.pseudo}
                        {friend.already_recommended && (
                          <span className="hint"> · {t('social.recommend.already')}</span>
                        )}
                      </span>
                    </label>
                  </li>
                ))}
              </ul>
            </fieldset>
            <div className="field">
              <label htmlFor={messageId}>{t('social.recommend.message')}</label>
              <textarea
                id={messageId}
                value={message}
                maxLength={MESSAGE_MAX}
                rows={3}
                aria-describedby={counterId}
                onChange={(event) => setMessage(event.target.value)}
              />
              <small id={counterId} className="hint">
                {t('social.recommend.counter', { count: MESSAGE_MAX - message.length })}
              </small>
            </div>
            {error !== null && (
              <p className="form-error" role="alert">
                {errorMessage(error, t)}
              </p>
            )}
            <button type="submit" disabled={busy || !online || chosen.length === 0}>
              {t('social.recommend.send')}
            </button>
          </form>
        ))}
    </section>
  )
}
