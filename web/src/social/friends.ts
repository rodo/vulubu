import { unwrap, type ApiClient } from '../api/client'
import type { components } from '../api/schema'
import type { UserSummary } from './api'

export type FriendRequest = components['schemas']['FriendRequest']

/** SOC-11: `sent`, or `friends` when they had already asked me (my request accepts theirs). */
export async function askFriend(client: ApiClient, pseudo: string): Promise<'sent' | 'friends'> {
  const body = unwrap(
    await client.POST('/users/{pseudo}/friend/', { params: { path: { pseudo } } }),
  )
  return body.state === 'friends' ? 'friends' : 'sent'
}

/**
 * SOC-11: cancels my pending request only; a friendship accepted meanwhile stays, and the state
 * says so (`friends`).
 */
export async function cancelFriendRequest(
  client: ApiClient,
  pseudo: string,
): Promise<'none' | 'friends'> {
  const body = unwrap(
    await client.DELETE('/users/{pseudo}/friend/', {
      params: { path: { pseudo }, query: { cancel: 'request' } },
    }),
  ) as { state: 'none' | 'friends' }
  return body.state
}

/** SOC-11: ends the friendship (after a confirmation); the follows stay. */
export async function removeFriend(client: ApiClient, pseudo: string): Promise<void> {
  unwrap(await client.DELETE('/users/{pseudo}/friend/', { params: { path: { pseudo } } }))
}

/** SOC-11, screen 16: the friend requests I received, newest first. */
export async function fetchFriendRequests(client: ApiClient): Promise<FriendRequest[]> {
  return unwrap(await client.GET('/me/friend-requests/'))
}

/** The badge: how many friend requests wait for an answer. */
export async function fetchFriendRequestCount(client: ApiClient): Promise<number> {
  return unwrap(await client.GET('/me/friend-requests/count/')).pending
}

/** Accept (we become friends, following each other) or decline (the sender is never told). */
export async function answerFriendRequest(
  client: ApiClient,
  id: number,
  answer: 'accept' | 'decline',
): Promise<void> {
  const options = { params: { path: { id } } }
  unwrap(
    answer === 'accept'
      ? await client.POST('/friend-requests/{id}/accept/', options)
      : await client.POST('/friend-requests/{id}/decline/', options),
  )
}

/** My friends, as a people list: friends follow each other. */
export async function fetchMyFriends(client: ApiClient): Promise<UserSummary[]> {
  const friends = unwrap(await client.GET('/me/friends/'))
  return friends.map(({ pseudo, avatar_url }) => ({ pseudo, avatar_url, is_following: true }))
}
