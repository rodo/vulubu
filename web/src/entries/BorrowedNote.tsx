import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { formatDate } from '../dates'
import { BORROWED_KEY, fetchBorrowed, openBorrowed } from './borrowed'
import { useApiClient } from './context'

/**
 * Issue #170, on the detail of one of my books: "Lent by <pseudo> since <date>" while a friend
 * lent it to me. Read only: only the lender ends the loan. Nothing offline or on an error.
 */
export function BorrowedNote({ workId }: { workId: string }) {
  const { t, i18n } = useTranslation()
  const client = useApiClient()
  const borrowed = useQuery({ queryKey: BORROWED_KEY, queryFn: () => fetchBorrowed(client) })
  const loan = borrowed.data ? openBorrowed(borrowed.data, workId) : null
  if (!loan) return null
  return (
    <p className="entry-text-block loan-open">
      {t('borrowed.lentBy', {
        pseudo: loan.lender?.pseudo ?? t('loans.deletedAccount'),
        date: formatDate(loan.lent_on, i18n.language),
      })}
    </p>
  )
}
