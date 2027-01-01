import { unwrap, type ApiClient } from '../api/client'
import type { Work } from '../entries/types'
import type { Candidate, LookupResult } from '../works/api'
import type { Performance } from './display'
import {
  fromCandidate,
  newVenueBodies,
  performanceBody,
  toShowBody,
  venueBody,
  type PerformanceValues,
  type ShowRole,
  type ShowValues,
  type SuggestRole,
  type Venue,
} from './form'

/** OEU-14: a part of the title and a town, both required (10 searches per minute). */
export async function lookupShow(
  client: ApiClient,
  q: string,
  city: string,
): Promise<LookupResult> {
  return unwrap(
    await client.GET('/works/lookup/', { params: { query: { type: 'show', q, city } } }),
  )
}

/** OEU-16: the names already typed for a role; nothing on any error (a free input then). */
export async function suggestNames(
  client: ApiClient,
  role: SuggestRole,
  q: string,
): Promise<string[]> {
  if (q.trim().length < 2) return []
  try {
    const found = unwrap(
      await client.GET('/names/suggest/', { params: { query: { role, q: q.trim() } } }),
    )
    return found.map((suggestion) => suggestion.name)
  } catch {
    return []
  }
}

/** OEU-17: known venues by name, in a town if given; nothing on any error. */
export async function searchVenues(client: ApiClient, q: string, city?: string): Promise<Venue[]> {
  if (q.trim().length < 2) return []
  try {
    const query = { q: q.trim(), ...(city?.trim() ? { city: city.trim() } : {}) }
    return unwrap(await client.GET('/venues/', { params: { query } }))
  } catch {
    return []
  }
}

/** The known venue nearest to a DATAtourisme address in its town (100 m at most), or null. */
async function nearbyVenue(
  client: ApiClient,
  insee: string,
  lat: number,
  lon: number,
): Promise<Venue | null> {
  try {
    const result = await client.GET('/venues/nearby/', { params: { query: { insee, lat, lon } } })
    return result.response.status === 200 ? (result.data ?? null) : null
  } catch {
    return null
  }
}

/**
 * OEU-14: a DATAtourisme result made into screen 15's form. The search gives the id of a known
 * venue at an address, not its name: it comes from the same nearby lookup.
 */
export async function prepareShow(client: ApiClient, candidate: Candidate): Promise<ShowValues> {
  const known = new Map<string, Venue>()
  const seen = new Set<string>()
  for (const { venue_id: id, place } of candidate.performances) {
    if (!id || seen.has(id) || !place?.insee || place.latitude === null) continue
    if (place.longitude === null) continue
    seen.add(id)
    const venue = await nearbyVenue(client, place.insee, place.latitude, place.longitude)
    if (venue) known.set(venue.id, venue)
  }
  return fromCandidate(candidate, known)
}

/**
 * OEU-15: the new venues first (idempotent on their id: sent again, the venue as first
 * created), then the show with its performances. [onVenueCreated]: each venue on the server.
 */
export async function createShow(
  client: ApiClient,
  values: ShowValues,
  onVenueCreated: (id: string) => void = () => {},
): Promise<Work> {
  for (const body of newVenueBodies(values)) {
    unwrap(await client.POST('/venues/', { body: body as never }))
    onVenueCreated(body.id)
  }
  // The schema only types the fields of an external result.
  return unwrap(await client.POST('/works/', { body: toShowBody(values) as never })) as Work
}

/**
 * OEU-18: a performance added to a show already in the catalogue, its new venue first. The id
 * is chosen by the form: sent again, the same performance; the same night at the same venue
 * answers with the existing one ([existed]).
 */
export async function addPerformance(
  client: ApiClient,
  workId: string,
  values: PerformanceValues,
  onVenueCreated: (id: string) => void = () => {},
): Promise<{ performance: Performance; existed: boolean }> {
  if (values.venue && !values.venue.known) {
    unwrap(await client.POST('/venues/', { body: venueBody(values.venue) as never }))
    onVenueCreated(values.venue.id)
  }
  const performance = unwrap(
    await client.POST('/works/{id}/performances/', {
      params: { path: { id: workId } },
      body: performanceBody(values),
    }),
  ) as Performance & { code?: string }
  return { performance, existed: performance.code === 'already_exists' }
}

/** OEU-18: the empty fields of a show filled in (the people of a role, company, URL). */
export interface ShowFill {
  names: Partial<Record<ShowRole, string[]>>
  company?: string
  url?: string
}

export async function fillShow(client: ApiClient, id: string, fill: ShowFill): Promise<Work> {
  const details: Record<string, unknown> = { ...fill.names }
  if (fill.company) details.company = fill.company
  if (fill.url) details.url = fill.url
  return unwrap(
    await client.PATCH('/works/{id}/', { params: { path: { id } }, body: { details } as never }),
  ) as Work
}
