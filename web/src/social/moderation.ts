import { unwrap, type ApiClient } from '../api/client'
import type { components } from '../api/schema'

export type Recommendation = components['schemas']['Recommendation']
export type Friend = components['schemas']['Friend']
export type ReportReason = components['schemas']['ReasonEnum']

/** SOC-10: my pending recommendations, newest first. */
export async function fetchRecommendations(client: ApiClient): Promise<Recommendation[]> {
  return unwrap(await client.GET('/recommendations/'))
}

/** The badge: how many recommendations wait for an answer. */
export async function fetchRecommendationCount(client: ApiClient): Promise<number> {
  return unwrap(await client.GET('/recommendations/count/')).pending
}

export async function answerRecommendation(
  client: ApiClient,
  id: number,
  answer: 'accept' | 'decline',
): Promise<void> {
  const options = { params: { path: { id } } }
  unwrap(
    answer === 'accept'
      ? await client.POST('/recommendations/{id}/accept/', options)
      : await client.POST('/recommendations/{id}/decline/', options),
  )
}

/** My mutual follows, with those who already have this work pending from me. */
export async function fetchFriends(client: ApiClient, workId: string): Promise<Friend[]> {
  return unwrap(await client.GET('/me/friends/', { params: { query: { work: workId } } }))
}

/** Sends a recommendation; `sent` counts the recipients, those already pending included. */
export async function recommend(
  client: ApiClient,
  workId: string,
  recipients: string[],
  message: string,
): Promise<number> {
  return unwrap(
    await client.POST('/recommendations/', {
      body: { work_id: workId, recipients, message },
    }),
  ).sent
}

/** SOC-8: block (idempotent; ends the follows both ways) or unblock. */
export async function setBlocked(
  client: ApiClient,
  pseudo: string,
  blocked: boolean,
): Promise<void> {
  const options = { params: { path: { pseudo } } }
  unwrap(
    blocked
      ? await client.POST('/users/{pseudo}/block/', options)
      : await client.DELETE('/users/{pseudo}/block/', options),
  )
}

export type ReportTarget =
  { pseudo: string } | { entry_id: string } | { recommendation_id: number } | { work_id: string }

/** SOC-8: one report, handled in the Django admin. */
export async function report(
  client: ApiClient,
  target: ReportTarget,
  reason: ReportReason,
  comment: string,
): Promise<void> {
  unwrap(await client.POST('/reports/', { body: { ...target, reason, comment } }))
}
