import { unwrap, type ApiClient } from '../api/client'
import type { components } from '../api/schema'
import type { UserSummary } from '../social/api'
import { fetchMyFriends } from '../social/friends'

export type Me = components['schemas']['Me']
export type MePatch = Pick<
  components['schemas']['PatchedMe'],
  'pseudo' | 'bio' | 'default_visibility' | 'language' | 'work_types' | 'work_types_order'
>

/** CPT-4: change my pseudo, bio, default visibility or language; CPT-7: my kinds of works and their order. */
export async function updateMe(client: ApiClient, patch: MePatch): Promise<Me> {
  return unwrap(await client.PATCH('/me/', { body: patch }))
}

/** CPT-4: a new avatar (re-encoded by the server as a square WebP, 5 MB at most). */
export async function uploadAvatar(client: ApiClient, file: File): Promise<Me> {
  return unwrap(
    await client.PUT('/me/avatar/', {
      // The schema types the file as a string; the browser sends the File itself.
      body: { file: '' },
      bodySerializer() {
        const form = new FormData()
        form.append('file', file)
        return form
      },
    }),
  )
}

/** Removes my avatar; the server answers with my profile (not in the schema). */
export async function removeAvatar(client: ApiClient): Promise<Me> {
  return unwrap(await client.DELETE('/me/avatar/')) as unknown as Me
}

/** CPT-6: all my data, as the server's JSON file. */
export async function exportData(client: ApiClient): Promise<Blob> {
  return unwrap(await client.GET('/me/export/', { parseAs: 'blob' })) as unknown as Blob
}

/** CPT-6: delete my account; the password is asked again, or the pseudo (Google account). */
export async function deleteAccount(
  client: ApiClient,
  confirmation: { password: string } | { pseudo: string },
): Promise<void> {
  // The schema has no body for DELETE me/, but the server reads one.
  const options = { body: confirmation } as unknown as Record<string, never>
  unwrap(await client.DELETE('/me/', options))
}

export type PeopleList = 'friends' | 'following' | 'followers' | 'blocked'

/** My friends (SOC-11), my following, my followers, or the accounts I blocked. */
export async function fetchPeople(client: ApiClient, list: PeopleList): Promise<UserSummary[]> {
  switch (list) {
    case 'friends':
      return fetchMyFriends(client)
    case 'following':
      return unwrap(await client.GET('/me/following/'))
    case 'followers':
      return unwrap(await client.GET('/me/followers/'))
    case 'blocked':
      return unwrap(await client.GET('/me/blocked/'))
  }
}

/** Saves a blob under `name`, as a download. */
export function saveFile(blob: Blob, name: string): void {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = name
  document.body.append(link)
  link.click()
  link.remove()
  // Safari needs the URL a moment after the click.
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
