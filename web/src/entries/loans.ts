import { todayIso } from '../dates'
import { toWrite, valuesOf } from './form'
import type { Entry, EntryWrite } from './types'

/* FIC-8 (issue #160): one of my books lent to a friend, until I get it back. */

export type Loan = Entry['loans'][number]

/** The loan still running, if any (at most one). */
export function openLoan(entry: Entry): Loan | null {
  return entry.loans.find((loan) => loan.returned_on == null) ?? null
}

/** The loans over, the latest first (the API sends them so). */
export function pastLoans(entry: Entry): Loan[] {
  return entry.loans.filter((loan) => loan.returned_on != null)
}

function loanWrites(entry: Entry): NonNullable<EntryWrite['loans']> {
  return entry.loans.map((loan) => ({
    id: loan.id,
    borrower: loan.borrower?.pseudo ?? null,
    lent_on: loan.lent_on,
    returned_on: loan.returned_on ?? null,
  }))
}

/** The entry as it is, with its loans: the PUT that changes only them. */
function withLoans(entry: Entry, loans: NonNullable<EntryWrite['loans']>): EntryWrite {
  return { ...toWrite(valuesOf(entry), entry.work, entry), loans }
}

/** Lend: a new loan to a friend (their pseudo), dated today. */
export function lendBody(
  entry: Entry,
  borrower: string,
  today = todayIso(),
  id: string = crypto.randomUUID(),
): EntryWrite {
  return withLoans(entry, [
    ...loanWrites(entry),
    { id, borrower, lent_on: today, returned_on: null },
  ])
}

/** "I got it back": the open loan ends today, never before it started. */
export function getBackBody(entry: Entry, today = todayIso()): EntryWrite {
  return withLoans(
    entry,
    loanWrites(entry).map((loan) =>
      loan.returned_on == null
        ? { ...loan, returned_on: today < loan.lent_on ? loan.lent_on : today }
        : loan,
    ),
  )
}

export interface LentBook {
  entry: Entry
  loan: Loan
}

/** Screen 18: my books lent now, then those returned; the latest first in each. */
export function lentBooks(entries: Entry[]): { current: LentBook[]; returned: LentBook[] } {
  const all = entries.flatMap((entry) => entry.loans.map((loan) => ({ entry, loan })))
  return {
    current: all
      .filter(({ loan }) => loan.returned_on == null)
      .sort((a, b) => b.loan.lent_on.localeCompare(a.loan.lent_on)),
    returned: all
      .filter(({ loan }) => loan.returned_on != null)
      .sort((a, b) => (b.loan.returned_on ?? '').localeCompare(a.loan.returned_on ?? '')),
  }
}
