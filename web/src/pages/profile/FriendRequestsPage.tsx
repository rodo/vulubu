import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { ApiError } from '../../api/client'
import { Avatar } from '../../components/Avatar'
import { formatDate } from '../../dates'
import { useApiClient } from '../../entries/context'
import { errorMessage } from '../../errors'
import { BlockButton } from '../../social/BlockButton'
import { answerFriendRequest, fetchFriendRequests, type FriendRequest } from '../../social/friends'
import { useOnline } from '../../useOnline'

/**
 * SOC-11, screen 16: the friend requests I received, read again each time the page shows (a
 * request may have been answered from the sender's page meanwhile).
 */
export function FriendRequestsPage() {
  const { t } = useTranslation()
  const client = useApiClient()
  const list = useQuery({
    queryKey: ['friend-requests', 'list'],
    queryFn: () => fetchFriendRequests(client),
    staleTime: 0,
  })
  const title = t('social.friendRequests.title')

  return (
    <section className="people">
      <Link to="/profile" className="back">
        {t('profile.back')}
      </Link>
      <h1>{title}</h1>
      {list.isPending && <p role="status">{t('common.loading')}</p>}
      {list.isError && (
        <div className="banner" role="alert">
          <p>{errorMessage(list.error, t)}</p>
          <button type="button" className="link" onClick={() => void list.refetch()}>
            {t('common.retry')}
          </button>
        </div>
      )}
      {list.data &&
        (list.data.length === 0 ? (
          <p className="empty">{t('social.friendRequests.empty')}</p>
        ) : (
          <ul className="people-list" aria-label={title}>
            {list.data.map((request) => (
              <li key={request.id} className="person friend-request">
                <RequestItem request={request} />
              </li>
            ))}
          </ul>
        ))}
    </section>
  )
}

function RequestItem({ request }: { request: FriendRequest }) {
  const { t, i18n } = useTranslation()
  const client = useApiClient()
  const queries = useQueryClient()
  const online = useOnline()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const { sender } = request

  async function refresh() {
    await Promise.all(
      ['friend-requests', 'profile', 'people-list', 'feed', 'user-entries'].map((key) =>
        queries.invalidateQueries({ queryKey: [key] }),
      ),
    )
  }

  async function answer(value: 'accept' | 'decline') {
    setBusy(true) // until the list is read again: no second tap
    setError(null)
    try {
      await answerFriendRequest(client, request.id, value)
      await refresh()
    } catch (caught) {
      // 404: no longer pending (answered from the sender's page): it just goes.
      if (caught instanceof ApiError && caught.status === 404) await refresh()
      else {
        setError(caught)
        setBusy(false)
      }
    }
  }

  return (
    <>
      <Link to={`/users/${encodeURIComponent(sender.pseudo)}`} className="person-link">
        <Avatar pseudo={sender.pseudo} url={sender.avatar_url} />
        <span>
          <span className="person-pseudo">{sender.pseudo}</span>
          <span className="hint person-bio">
            {formatDate(request.created_at.slice(0, 10), i18n.language)}
          </span>
        </span>
      </Link>
      <div className="inline">
        <button
          type="button"
          onClick={() => void answer('accept')}
          disabled={busy || !online}
          aria-label={t('social.friendRequests.acceptFrom', { pseudo: sender.pseudo })}
        >
          {t('social.friendRequests.accept')}
        </button>
        <button
          type="button"
          className="outline"
          onClick={() => void answer('decline')}
          disabled={busy || !online}
          aria-label={t('social.friendRequests.declineFrom', { pseudo: sender.pseudo })}
        >
          {t('social.friendRequests.decline')}
        </button>
        <BlockButton pseudo={sender.pseudo} blocked={false} />
      </div>
      {error !== null && (
        <p className="form-error" role="alert">
          {errorMessage(error, t)}
        </p>
      )}
    </>
  )
}
