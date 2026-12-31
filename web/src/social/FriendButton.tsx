import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useApiClient } from '../entries/context'
import { errorMessage } from '../errors'
import { useOnline } from '../useOnline'
import type { PublicProfile } from './api'
import { askFriend, cancelFriendRequest, removeFriend } from './friends'

type Friendship = 'none' | 'sent' | 'received' | 'friends'

function friendshipOf(profile: PublicProfile): Friendship {
  return profile.is_friend ? 'friends' : profile.friend_request
}

/**
 * SOC-11: ask to be friends ("Accept as friend" when they asked first), cancel my request, or
 * end the friendship after a confirmation (the follows stay). Friends see each other's entries
 * shared with friends, and only friends can recommend a work to each other.
 */
export function FriendButton({ profile }: { profile: PublicProfile }) {
  const { t } = useTranslation()
  const client = useApiClient()
  const queries = useQueryClient()
  const online = useOnline()
  const read = friendshipOf(profile)
  const [state, setState] = useState(read)
  // A new reading of the profile (after an answer elsewhere) wins over the last action here.
  const [lastRead, setLastRead] = useState(read)
  if (read !== lastRead) {
    setLastRead(read)
    setState(read)
  }
  const [confirming, setConfirming] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const { pseudo } = profile

  async function run(action: () => Promise<Friendship>) {
    setBusy(true)
    setError(null)
    try {
      setState(await action())
      setConfirming(false)
      // Counts, lists, the badge and the entries shared with friends all may change.
      await Promise.all(
        ['profile', 'people-list', 'friend-requests', 'feed', 'user-entries'].map((key) =>
          queries.invalidateQueries({ queryKey: [key] }),
        ),
      )
    } catch (caught) {
      setError(caught)
    } finally {
      setBusy(false)
    }
  }

  const ask = () => run(() => askFriend(client, pseudo))
  // Never ends a friendship: if they accepted meanwhile, the button turns to "Friends".
  const cancel = () => run(() => cancelFriendRequest(client, pseudo))
  const remove = () =>
    run(async () => {
      await removeFriend(client, pseudo)
      return 'none'
    })
  const disabled = busy || !online

  let content
  if (state === 'friends' && confirming) {
    content = (
      <div className="confirm" role="group" aria-label={t('social.friend.endTitle')}>
        <p>{t('social.friend.endText', { pseudo })}</p>
        <div className="inline">
          <button
            type="button"
            className="danger"
            onClick={() => void remove()}
            disabled={disabled}
          >
            {t('social.friend.end')}
          </button>
          <button type="button" className="outline" onClick={() => setConfirming(false)}>
            {t('common.cancel')}
          </button>
        </div>
      </div>
    )
  } else if (state === 'friends') {
    content = (
      <button type="button" className="outline" aria-pressed onClick={() => setConfirming(true)}>
        {t('social.friend.friends')}
      </button>
    )
  } else if (state === 'sent') {
    // A tap cancels the request.
    content = (
      <button
        type="button"
        className="outline"
        aria-pressed
        onClick={() => void cancel()}
        disabled={disabled}
      >
        {t('social.friend.sent')}
        <span className="visually-hidden">{`, ${t('social.friend.cancelHint')}`}</span>
      </button>
    )
  } else {
    content = (
      <button type="button" onClick={() => void ask()} disabled={disabled}>
        {state === 'received' ? t('social.friend.accept') : t('social.friend.add')}
      </button>
    )
  }

  return (
    <span className="friend">
      {content}
      {error !== null && (
        <small className="field-error" role="alert">
          {errorMessage(error, t)}
        </small>
      )}
    </span>
  )
}
