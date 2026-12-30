import { unwrap, type ApiClient } from '../api/client'
import type { components } from '../api/schema'
import type { WorkType } from '../entries/types'

export type SharedEntry = components['schemas']['SharedEntry']
export type SharedEntryPage = components['schemas']['SharedEntryPage']
export type UserSummary = components['schemas']['UserSummary']
export type PublicProfile = components['schemas']['PublicProfile']
export type WorkDetail = components['schemas']['WorkDetail']

/** SOC-2: the latest visible entries of the accounts I follow (cursor pagination). */
export async function feedPage(
  client: ApiClient,
  type: WorkType | null,
  cursor: string | null,
): Promise<SharedEntryPage> {
  const query = { ...(type ? { type } : {}), ...(cursor ? { cursor } : {}) }
  return unwrap(await client.GET('/feed/', { params: { query } }))
}

/** SOC-3: the shared entries on a work I may read, newest first. */
export async function workEntriesPage(
  client: ApiClient,
  id: string,
  cursor: string | null,
): Promise<SharedEntryPage> {
  return unwrap(
    await client.GET('/works/{id}/entries/', {
      params: { path: { id }, query: cursor ? { cursor } : {} },
    }),
  )
}

/** SOC-4: the entries of a user I may see. */
export async function userEntriesPage(
  client: ApiClient,
  pseudo: string,
  type: WorkType | null,
  cursor: string | null,
): Promise<SharedEntryPage> {
  const query = { ...(type ? { type } : {}), ...(cursor ? { cursor } : {}) }
  return unwrap(
    await client.GET('/users/{pseudo}/entries/', { params: { path: { pseudo }, query } }),
  )
}

export async function fetchWorkDetail(client: ApiClient, id: string): Promise<WorkDetail> {
  return unwrap(await client.GET('/works/{id}/', { params: { path: { id } } }))
}

export async function fetchProfile(client: ApiClient, pseudo: string): Promise<PublicProfile> {
  return unwrap(await client.GET('/users/{pseudo}/', { params: { path: { pseudo } } }))
}

/** Users whose pseudo starts with `q` (2 characters at least). */
export async function searchUsers(client: ApiClient, q: string): Promise<UserSummary[]> {
  return unwrap(await client.GET('/users/', { params: { query: { q } } }))
}

/** Screen 11: a visible entry; 404 when it is hidden or gone, without telling which. */
export async function fetchSharedEntry(client: ApiClient, id: string): Promise<SharedEntry> {
  return unwrap(await client.GET('/shared-entries/{id}/', { params: { path: { id } } }))
}

/** SOC-1: follow (idempotent) or stop following. */
export async function setFollowing(
  client: ApiClient,
  pseudo: string,
  following: boolean,
): Promise<void> {
  const options = { params: { path: { pseudo } } }
  const result = following
    ? await client.POST('/users/{pseudo}/follow/', options)
    : await client.DELETE('/users/{pseudo}/follow/', options)
  unwrap(result)
}

/** SOC-12: a new public link (30 days) to the work of one of my entries; null when it cannot be made. */
export async function createShareLink(client: ApiClient, entryId: string): Promise<string | null> {
  try {
    const body = unwrap(
      await client.POST('/entries/{id}/share/', { params: { path: { id: entryId } } }),
    )
    return body.url
  } catch {
    return null // offline, not synced yet, throttled: the message goes without its link
  }
}
