import { unwrap, type ApiClient } from '../api/client'
import type { components } from '../api/schema'
import type { StreamingPlatform } from './platforms'

export type Viewing = components['schemas']['Viewing']

/** Issue #139: the latest viewing of each person I may see, mine first, then my friends'. */
export async function workViewings(client: ApiClient, workId: string): Promise<Viewing[]> {
  return unwrap(await client.GET('/works/{id}/viewings/', { params: { path: { id: workId } } }))
}

/** Adds one of my viewings; idempotent on `id`, chosen by the app. */
export async function putViewing(
  client: ApiClient,
  id: string,
  workId: string,
  platform: StreamingPlatform,
): Promise<void> {
  unwrap(
    await client.PUT('/viewings/{id}/', {
      params: { path: { id } },
      body: { work_id: workId, platform },
    }),
  )
}

export async function deleteViewing(client: ApiClient, id: string): Promise<void> {
  const result = await client.DELETE('/viewings/{id}/', { params: { path: { id } } })
  // Already gone (another tab): the same result.
  if (result.response.status !== 404) unwrap(result)
}
