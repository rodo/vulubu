import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { Artwork } from '../../components/Artwork'
import { formatDate } from '../../dates'
import { useMyEntries } from '../../entries/context'
import { useBorrowerName } from '../../entries/LoanSection'
import { lentBooks, type LentBook } from '../../entries/loans'

/** Screen 18 (FIC-8), the "Lent" tab of my loans: my books lent now, then returned; each opens
 * its entry. */
export function LentBooks() {
  const { t } = useTranslation()
  const { entries } = useMyEntries()
  if (entries === null) return <p role="status">{t('common.loading')}</p>
  const { current, returned } = lentBooks(entries)
  return (
    <>
      {current.length === 0 && returned.length === 0 ? (
        <p className="empty">{t('loans.empty')}</p>
      ) : (
        <>
          {current.length > 0 && <LentList heading={t('loans.current')} items={current} />}
          {returned.length > 0 && <LentList heading={t('loans.returned')} items={returned} />}
        </>
      )}
    </>
  )
}

function LentList({ heading, items }: { heading: string; items: LentBook[] }) {
  const { t, i18n } = useTranslation()
  const name = useBorrowerName()
  const day = (iso: string) => formatDate(iso, i18n.language)
  return (
    <>
      <h2>{heading}</h2>
      <ul className="people-list" aria-label={heading}>
        {items.map(({ entry, loan }) => (
          <li key={loan.id}>
            <Link to={`/entries/${entry.id}`} className="person-link lent-book">
              <Artwork work={entry.work} small />
              <span>
                <span>{entry.work.title}</span>
                <span className="hint">
                  {loan.returned_on
                    ? t('loans.fromTo', {
                        pseudo: name(loan),
                        from: day(loan.lent_on),
                        to: day(loan.returned_on),
                      })
                    : t('loans.since', { pseudo: name(loan), date: day(loan.lent_on) })}
                </span>
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </>
  )
}
