import { unwrap, type ApiClient } from '../api/client'
import type { components } from '../api/schema'

/* Issue #170: the books my friends lent me (`me/borrowed/`), read only. */

export type BorrowedLoan = components['schemas']['BorrowedLoan']

export const BORROWED_KEY = ['borrowed'] as const

export async function fetchBorrowed(client: ApiClient): Promise<BorrowedLoan[]> {
  return unwrap(await client.GET('/me/borrowed/'))
}

/** The book lent to me now, if I have it (at most one per work in practice). */
export function openBorrowed(loans: BorrowedLoan[], workId: string): BorrowedLoan | null {
  return loans.find((loan) => loan.work.id === workId && loan.returned_on == null) ?? null
}

/** Screen 18 bis: current loans, then the returned ones (the API sends them in this order). */
export function borrowedBooks(loans: BorrowedLoan[]): {
  current: BorrowedLoan[]
  returned: BorrowedLoan[]
} {
  return {
    current: loans.filter((loan) => loan.returned_on == null),
    returned: loans.filter((loan) => loan.returned_on != null),
  }
}
