import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Avatar } from '../components/Avatar'
import { formatDate } from '../dates'
import { errorMessage } from '../errors'
import { fetchMyFriends } from '../social/friends'
import { useOnline } from '../useOnline'
import { useApiClient, useEntriesRepository } from './context'
import { getBackBody, lendBody, openLoan, pastLoans, type Loan } from './loans'
import type { Entry } from './types'

/** The borrower's pseudo, or "a deleted account" once they deleted it. */
export function useBorrowerName() {
  const { t } = useTranslation()
  return (loan: Loan) => loan.borrower?.pseudo ?? t('loans.deletedAccount')
}

/**
 * FIC-8, on the detail of one of my books: Lend (my friends to pick from), or the open loan and
 * "I got it back"; then the past loans. Online only, like every write of the web app.
 */
export function LoanSection({ entry }: { entry: Entry }) {
  const { t, i18n } = useTranslation()
  const repository = useEntriesRepository()
  const online = useOnline()
  const name = useBorrowerName()
  const [picking, setPicking] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const open = openLoan(entry)
  const past = pastLoans(entry)
  const day = (iso: string) => formatDate(iso, i18n.language)

  async function save(body: Parameters<typeof repository.save>[1]) {
    setBusy(true)
    setError(null)
    try {
      await repository.save(entry.id, body)
      setPicking(false)
    } catch (caught) {
      setError(caught)
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="entry-text-block loans" aria-label={t('loans.section')}>
      {open ? (
        <>
          <p className="loan-open">
            {t('loans.lentTo', { pseudo: name(open), date: day(open.lent_on) })}
          </p>
          <button
            type="button"
            className="secondary"
            disabled={busy || !online}
            onClick={() => void save(getBackBody(entry))}
          >
            {t('loans.gotBack')}
          </button>
        </>
      ) : picking ? (
        <FriendPicker
          disabled={busy}
          onPick={(pseudo) => void save(lendBody(entry, pseudo))}
          onCancel={() => setPicking(false)}
        />
      ) : (
        <button
          type="button"
          className="secondary"
          disabled={!online}
          onClick={() => setPicking(true)}
        >
          {t('loans.lend')}
        </button>
      )}
      {error !== null && (
        <p className="form-error" role="alert">
          {errorMessage(error, t)}
        </p>
      )}
      {past.length > 0 && (
        <ul className="loans-past">
          {past.map((loan) => (
            <li key={loan.id} className="hint">
              {t('loans.past', {
                pseudo: name(loan),
                from: day(loan.lent_on),
                to: day(loan.returned_on ?? loan.lent_on),
              })}
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

/** My friends (`me/friends/`, never a blocked user), each a button that lends to them. */
function FriendPicker({
  disabled,
  onPick,
  onCancel,
}: {
  disabled: boolean
  onPick: (pseudo: string) => void
  onCancel: () => void
}) {
  const { t } = useTranslation()
  const client = useApiClient()
  const friends = useQuery({
    queryKey: ['people-list', 'friends'],
    queryFn: () => fetchMyFriends(client),
    staleTime: 0,
  })
  return (
    <div role="group" aria-label={t('loans.pick')}>
      <p>{t('loans.pick')}</p>
      {friends.isPending && <p role="status">{t('common.loading')}</p>}
      {friends.isError && (
        <p className="form-error" role="alert">
          {errorMessage(friends.error, t)}
        </p>
      )}
      {friends.data &&
        (friends.data.length === 0 ? (
          <p className="empty">{t('loans.noFriends')}</p>
        ) : (
          <ul className="people-list">
            {friends.data.map((friend) => (
              <li key={friend.pseudo}>
                <button
                  type="button"
                  className="person-link link"
                  disabled={disabled}
                  onClick={() => onPick(friend.pseudo)}
                >
                  <Avatar pseudo={friend.pseudo} url={friend.avatar_url} />
                  <span>{friend.pseudo}</span>
                </button>
              </li>
            ))}
          </ul>
        ))}
      <button type="button" className="link" onClick={onCancel}>
        {t('common.cancel')}
      </button>
    </div>
  )
}
