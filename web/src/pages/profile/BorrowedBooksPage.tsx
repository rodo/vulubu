import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { Artwork } from '../../components/Artwork'
import { formatDate } from '../../dates'
import {
  BORROWED_KEY,
  borrowedBooks,
  fetchBorrowed,
  type BorrowedLoan,
} from '../../entries/borrowed'
import { useApiClient, useMyEntries } from '../../entries/context'
import { errorMessage } from '../../errors'
import { myEntryFor } from '../../social/quickAdd'
import { QuickAdd } from '../../social/QuickAdd'

/**
 * Issue #170, from my profile: the books my friends lent me now, then those returned. Each opens
 * my entry of the book; without one, the work, and "+ to read" adds it to my vulubu.
 */
export function BorrowedBooksPage() {
  const { t } = useTranslation()
  const client = useApiClient()
  const borrowed = useQuery({
    queryKey: BORROWED_KEY,
    queryFn: () => fetchBorrowed(client),
    staleTime: 0,
  })
  return (
    <section className="lent-books">
      <Link to="/profile" className="back">
        {t('profile.back')}
      </Link>
      <h1>{t('borrowed.title')}</h1>
      {borrowed.isPending && <p role="status">{t('common.loading')}</p>}
      {borrowed.isError && (
        <p className="form-error" role="alert">
          {errorMessage(borrowed.error, t)}
        </p>
      )}
      {borrowed.data &&
        (borrowed.data.length === 0 ? (
          <p className="empty">{t('borrowed.empty')}</p>
        ) : (
          <BorrowedLists loans={borrowed.data} />
        ))}
    </section>
  )
}

function BorrowedLists({ loans }: { loans: BorrowedLoan[] }) {
  const { t } = useTranslation()
  const { current, returned } = borrowedBooks(loans)
  return (
    <>
      {current.length > 0 && <BorrowedList heading={t('borrowed.current')} items={current} />}
      {returned.length > 0 && <BorrowedList heading={t('loans.returned')} items={returned} />}
    </>
  )
}

function BorrowedList({ heading, items }: { heading: string; items: BorrowedLoan[] }) {
  const { t, i18n } = useTranslation()
  const { entries } = useMyEntries()
  const day = (iso: string) => formatDate(iso, i18n.language)
  return (
    <>
      <h2>{heading}</h2>
      <ul className="people-list" aria-label={heading}>
        {items.map((loan) => {
          const mine = myEntryFor(entries, loan.work.id)
          const pseudo = loan.lender?.pseudo ?? t('loans.deletedAccount')
          return (
            <li key={loan.id} className="borrowed-book">
              <Link
                to={mine ? `/entries/${mine.id}` : `/works/${loan.work.id}`}
                className="person-link lent-book"
              >
                <Artwork work={loan.work} small />
                <span>
                  <span>{loan.work.title}</span>
                  <span className="hint">
                    {loan.returned_on
                      ? t('borrowed.fromTo', {
                          pseudo,
                          from: day(loan.lent_on),
                          to: day(loan.returned_on),
                        })
                      : t('borrowed.since', { pseudo, date: day(loan.lent_on) })}
                  </span>
                </span>
              </Link>
              {!mine && entries !== null && <QuickAdd work={loan.work} variant="split" />}
            </li>
          )
        })}
      </ul>
    </>
  )
}
