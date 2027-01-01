import { unwrap, type ApiClient } from '../api/client'
import type { components } from '../api/schema'
import type { BookKind, Work } from '../entries/types'

export type LookupResult = components['schemas']['LookupResult']
export type Candidate = components['schemas']['Candidate']

/** The types the web app adds; a show has its own search and form (#107). Shows are only
 *  offered once the app announces them (SUPPORTED_WORK_TYPES, my kinds of works). */
export const ADDABLE_TYPES = ['book', 'film', 'series', 'video', 'show'] as const
export type AddableType = (typeof ADDABLE_TYPES)[number]

export interface LookupParams {
  type: AddableType
  q?: string
  author?: string
  isbn?: string
  url?: string
}

/** OEU-1, OEU-2, OEU-11: the shared catalogue, then the providers (30 per minute). */
export async function lookup(client: ApiClient, params: LookupParams): Promise<LookupResult> {
  return unwrap(await client.GET('/works/lookup/', { params: { query: params } }))
}

export async function fetchWork(client: ApiClient, id: string): Promise<Work> {
  return unwrap(await client.GET('/works/{id}/', { params: { path: { id } } })) as Work
}

/** A result picked in the list: the server fetches it again and creates it, or returns the
 *  catalogued one (OEU-5). `isbn`: the ISBN searched, kept on the book. */
export async function createFromCandidate(
  client: ApiClient,
  candidate: Candidate,
  isbn: string | null,
): Promise<Work> {
  const body = {
    type: candidate.type as AddableType,
    provider: candidate.provider,
    external_id: candidate.external_id,
    ...(isbn ? { isbn } : {}),
  }
  return unwrap(await client.POST('/works/', { body })) as Work
}

/** The body of a work typed by hand (OEU-4), see manual.ts. */
export interface ManualWorkBody {
  type: Exclude<AddableType, 'video' | 'show'>
  title: string
  original_title?: string
  year?: number
  details: Record<string, unknown>
}

export async function createManual(client: ApiClient, body: ManualWorkBody): Promise<Work> {
  // The schema only types the fields of an external result.
  return unwrap(await client.POST('/works/', { body: body as never })) as Work
}

export interface BookFill {
  publisher?: string
  collection?: string
  kind?: BookKind
}

/** OEU-10: fill the empty publisher, collection or form of a book of my list. */
export async function fillBook(client: ApiClient, id: string, details: BookFill): Promise<Work> {
  return unwrap(
    await client.PATCH('/works/{id}/', { params: { path: { id } }, body: { details } }),
  ) as Work
}
