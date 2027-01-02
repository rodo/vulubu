import { useTranslation } from 'react-i18next'
import { Link, useSearchParams } from 'react-router'
import { BorrowedBooks } from './BorrowedBooksPage'
import { LentBooks } from './LentBooksPage'

const TABS = ['borrowed', 'lent'] as const
type LoansTab = (typeof TABS)[number]

/**
 * Screen 18 (FIC-8, issue #170), from my profile: one screen for my loans, with a "Borrowed" tab
 * first and a "Lent" tab. The tab is in the address (`?tab=lent`), so going back keeps it.
 */
export function LoansPage() {
  const { t } = useTranslation()
  const [params, setParams] = useSearchParams()
  const tab: LoansTab = params.get('tab') === 'lent' ? 'lent' : 'borrowed'
  return (
    <section className="lent-books">
      <Link to="/profile" className="back">
        {t('profile.back')}
      </Link>
      <h1>{t('loans.screenTitle')}</h1>
      <div className="tabs" role="group" aria-label={t('loans.screenTitle')}>
        {TABS.map((value) => (
          <button
            key={value}
            type="button"
            className="tab"
            aria-pressed={tab === value}
            onClick={() => setParams(value === 'borrowed' ? {} : { tab: value }, { replace: true })}
          >
            {t(`loans.tabs.${value}`)}
          </button>
        ))}
      </div>
      {tab === 'borrowed' ? <BorrowedBooks /> : <LentBooks />}
    </section>
  )
}
