import type { components } from '../api/schema'
import { todayIso } from '../dates'
import type { Candidate } from '../works/api'

export type Venue = components['schemas']['Venue']
export type Place = components['schemas']['Place']

/** Issue #107: a show typed in screen 15 (OEU-15), as ShowForm.kt in the Android app. */

export const SHOW_KINDS = [
  'theatre',
  'concert',
  'dance',
  'opera',
  'musical',
  'comedy',
  'circus',
  'puppetry',
  'other',
] as const
export type ShowKind = (typeof SHOW_KINDS)[number]

/** The people of a show by role (decision 33): the details key, and the `names/suggest/` role. */
export const SHOW_ROLES = [
  'playwrights',
  'directors',
  'cast_members',
  'performers',
  'opening_acts',
] as const
export type ShowRole = (typeof SHOW_ROLES)[number]

export type SuggestRole =
  'playwright' | 'director' | 'cast' | 'performer' | 'opening_act' | 'company'

export const SUGGEST_ROLE: Record<ShowRole, SuggestRole> = {
  playwrights: 'playwright',
  directors: 'director',
  cast_members: 'cast',
  performers: 'performer',
  opening_acts: 'opening_act',
}

const STAGE_KINDS: readonly ShowKind[] = ['theatre', 'opera', 'musical']

/** Playwrights and directors belong to stage kinds, opening acts to concerts; no kind: all. */
export function roleAllowed(role: ShowRole, kind: ShowKind | ''): boolean {
  if (role === 'playwrights' || role === 'directors') return !kind || STAGE_KINDS.includes(kind)
  if (role === 'opening_acts') return !kind || kind === 'concert'
  return true
}

export function rolesFor(kind: ShowKind | ''): ShowRole[] {
  return SHOW_ROLES.filter((role) => roleAllowed(role, kind))
}

/** The server's limits (docs/data-model.md § 5). */
export const SHOW_LIMITS = {
  title: 500,
  synopsis: 2000,
  text: 200,
  address: 300,
  url: 500,
  duration: 10000,
  names: 20,
  name: 200,
  postalCode: 10,
}

/** The server's check of a postal code (docs/data-model.md § 5.5). */
const POSTAL_CODE = /^[0-9A-Z][0-9A-Z -]{1,8}[0-9A-Z]$/
const WEB_URL = /^https?:\/\/\S+$/

/**
 * The venue of a performance (OEU-17): a known one picked by its name, or a new one typed
 * here and created with the show.
 */
export interface VenueChoice {
  id: string
  name: string
  city: string
  street_address: string
  postal_code: string
  website: string
  /** Picked among the server's venues; a new venue otherwise. */
  known: boolean
  /** From a DATAtourisme address: its town code and coordinates. */
  insee: string | null
  latitude: number | null
  longitude: number | null
}

/** A venue as a line: its name and town. */
export function venueText(venue: VenueChoice | null): string {
  return venue ? [venue.name, venue.city].filter(Boolean).join(', ') : ''
}

export function knownVenue(venue: Venue): VenueChoice {
  return {
    id: venue.id,
    name: venue.name,
    city: venue.city ?? '',
    street_address: venue.street_address ?? '',
    postal_code: venue.postal_code ?? '',
    website: venue.website ?? '',
    known: true,
    insee: venue.insee,
    latitude: venue.latitude,
    longitude: venue.longitude,
  }
}

/** A DATAtourisme address: everything but the name, which the user types (OEU-17). */
export function venueAt(place: Place): VenueChoice {
  return {
    id: crypto.randomUUID(),
    name: '',
    city: place.city ?? '',
    street_address: place.street_address ?? '',
    postal_code: place.postal_code ?? '',
    website: '',
    known: false,
    insee: place.insee,
    latitude: place.latitude,
    longitude: place.longitude,
  }
}

export function newVenue(name: string): VenueChoice {
  return {
    id: crypto.randomUUID(),
    name: name.trim(),
    city: '',
    street_address: '',
    postal_code: '',
    website: '',
    known: false,
    insee: null,
    latitude: null,
    longitude: null,
  }
}

/** One performance: the venue is required, the date and times are not (decision 33). */
export interface PerformanceValues {
  id: string
  venue: VenueChoice | null
  hall: string
  /** YYYY-MM-DD, or empty. */
  date: string
  /** HH:MM, or empty. */
  startsAt: string
  endsAt: string
  /** A DATAtourisme date is kept only when checked (issue #79); a typed one always is. */
  included: boolean
  fromDatatourisme: boolean
  /** The record's time zone; the browser's for a typed performance. */
  timezone: string | null
}

export function newPerformance(): PerformanceValues {
  return {
    id: crypto.randomUUID(),
    venue: null,
    hall: '',
    date: '',
    startsAt: '',
    endsAt: '',
    included: true,
    fromDatatourisme: false,
    timezone: null,
  }
}

export interface ShowValues {
  /** The show's id, chosen once: sent again after a lost answer, the same show (idempotent). */
  id: string
  title: string
  kind: ShowKind | ''
  synopsis: string
  /** Minutes. */
  duration: string
  url: string
  names: Partial<Record<ShowRole, string[]>>
  company: string
  performances: PerformanceValues[]
  /** Prefilled from this DATAtourisme record (OEU-14); the server checks it at creation. */
  datatourismeUuid: string | null
  /** Who published the record, credited on the form (Licence Ouverte). */
  producer: string | null
  /** The record's contact: often the venue's name, proposed for it (OEU-17). */
  contactName: string | null
}

export function emptyShow(title = ''): ShowValues {
  return {
    id: crypto.randomUUID(),
    title: title.slice(0, SHOW_LIMITS.title),
    kind: '',
    synopsis: '',
    duration: '',
    url: '',
    names: {},
    company: '',
    performances: [newPerformance()],
    datatourismeUuid: null,
    producer: null,
    contactName: null,
  }
}

export type VenueProblem =
  'venueMissing' | 'venueName' | 'venueCity' | 'venueAddress' | 'venuePostalCode' | 'venueWebsite'
export type PerformanceProblem = VenueProblem | 'hall' | 'timeNeedsDate' | 'endNeedsStart'
export type ShowProblem =
  'title' | 'synopsis' | 'duration' | 'url' | 'company' | 'names' | 'performanceMissing'

/** What a new venue lacks or gets wrong; nothing for a known venue. */
export function venueProblems(venue: VenueChoice): VenueProblem[] {
  if (venue.known) return []
  const problems: VenueProblem[] = []
  const name = venue.name.trim()
  if (!name || name.length > SHOW_LIMITS.text) problems.push('venueName')
  if (venue.city.trim().length > SHOW_LIMITS.text) problems.push('venueCity')
  if (venue.street_address.trim().length > SHOW_LIMITS.address) problems.push('venueAddress')
  const postal = venue.postal_code.trim().toUpperCase()
  if (postal && !POSTAL_CODE.test(postal)) problems.push('venuePostalCode')
  const site = venue.website.trim()
  if (site && (!site.startsWith('https://') || site.length > SHOW_LIMITS.url)) {
    problems.push('venueWebsite')
  }
  return problems
}

export function performanceProblems(performance: PerformanceValues): PerformanceProblem[] {
  const problems: PerformanceProblem[] = performance.venue
    ? venueProblems(performance.venue)
    : ['venueMissing']
  if (performance.hall.trim().length > SHOW_LIMITS.text) problems.push('hall')
  if (performance.startsAt && !performance.date) problems.push('timeNeedsDate')
  if (performance.endsAt && !performance.startsAt) problems.push('endNeedsStart')
  return problems
}

/** The performances saved: the typed ones and the checked DATAtourisme dates. */
export function keptPerformances(values: ShowValues): PerformanceValues[] {
  return values.performances.filter((performance) => performance.included)
}

/** The names of a role kept at save: trimmed, without blanks nor repeats; none off its kind. */
export function namesOf(values: ShowValues, role: ShowRole): string[] {
  if (!roleAllowed(role, values.kind)) return []
  const names = (values.names[role] ?? []).map((name) => name.trim()).filter(Boolean)
  return [...new Set(names)]
}

function durationMinutes(values: ShowValues): number | null {
  const text = values.duration.trim()
  return text && /^\d+$/.test(text) ? Number(text) : null
}

export function showProblems(values: ShowValues): ShowProblem[] {
  const problems: ShowProblem[] = []
  const title = values.title.trim()
  if (!title || title.length > SHOW_LIMITS.title) problems.push('title')
  if (values.synopsis.trim().length > SHOW_LIMITS.synopsis) problems.push('synopsis')
  if (values.duration.trim()) {
    const minutes = durationMinutes(values)
    if (minutes === null || minutes < 1 || minutes > SHOW_LIMITS.duration) {
      problems.push('duration')
    }
  }
  const url = values.url.trim()
  if (url && (!WEB_URL.test(url) || url.length > SHOW_LIMITS.url)) problems.push('url')
  if (values.company.trim().length > SHOW_LIMITS.text) problems.push('company')
  const tooMany = rolesFor(values.kind).some((role) => {
    const names = namesOf(values, role)
    return names.length > SHOW_LIMITS.names || names.some((n) => n.length > SHOW_LIMITS.name)
  })
  if (tooMany) problems.push('names')
  if (keptPerformances(values).length === 0) problems.push('performanceMissing')
  return problems
}

export function isValidShow(values: ShowValues): boolean {
  return (
    showProblems(values).length === 0 &&
    keptPerformances(values).every((p) => performanceProblems(p).length === 0)
  )
}

function text(details: Record<string, unknown>, key: string): string | null {
  const value = details[key]
  return typeof value === 'string' && value ? value : null
}

/** "20:30:00" → "20:30", the value of a time input. */
function hhmm(time: string | null): string {
  return time ? time.slice(0, 5) : ''
}

/**
 * Screen 15 prefilled from a DATAtourisme result (OEU-14): its dates to check, the next one
 * checked; one venue per address, the known venue there when the server found one ([venues],
 * by id), else the address to name.
 */
export function fromCandidate(
  candidate: Candidate,
  venues: ReadonlyMap<string, Venue> = new Map(),
  today = todayIso(),
): ShowValues {
  // The server sorts the dates by their distance to today, past ones too: check the next one.
  const next = candidate.performances.findIndex((p) => !!p.starts_on && p.starts_on >= today)
  const checked = next >= 0 ? next : 0
  const details = candidate.details
  const byPlace = new Map<string, VenueChoice | null>()
  const performances = candidate.performances.map((p, index): PerformanceValues => {
    const place = p.place
    const key =
      p.venue_id ??
      (place ? `${place.insee}|${place.latitude}|${place.longitude}|${place.street_address}` : '')
    if (!byPlace.has(key)) {
      const known = p.venue_id ? venues.get(p.venue_id) : undefined
      byPlace.set(key, known ? knownVenue(known) : place ? venueAt(place) : null)
    }
    return {
      id: crypto.randomUUID(),
      venue: byPlace.get(key) ?? null,
      hall: '',
      date: p.starts_on ?? '',
      startsAt: hhmm(p.starts_at),
      endsAt: hhmm(p.ends_at),
      included: index === checked,
      fromDatatourisme: true,
      timezone: p.timezone || null,
    }
  })
  const kind = text(details, 'kind')
  return {
    ...emptyShow(candidate.title),
    kind: SHOW_KINDS.includes(kind as ShowKind) ? (kind as ShowKind) : '',
    synopsis: candidate.synopsis.slice(0, SHOW_LIMITS.synopsis),
    url: text(details, 'url') ?? '',
    performances: performances.length ? performances : [newPerformance()],
    datatourismeUuid: text(details, 'datatourisme_uuid') ?? candidate.external_id,
    producer: candidate.attribution?.producer ?? text(details, 'datatourisme_producer'),
    contactName: candidate.contact_name?.trim() || null,
  }
}

export interface VenueBody {
  id: string
  name: string
  street_address?: string
  postal_code?: string
  city?: string
  insee?: string
  latitude?: number
  longitude?: number
  website?: string
}

/** POST venues/: a new venue, its fields typed or taken from DATAtourisme. */
export function venueBody(venue: VenueChoice): VenueBody {
  const body: VenueBody = { id: venue.id, name: venue.name.trim() }
  const street = venue.street_address.trim()
  const postal = venue.postal_code.trim().toUpperCase()
  const city = venue.city.trim()
  const website = venue.website.trim()
  if (street) body.street_address = street
  if (postal) body.postal_code = postal
  if (city) body.city = city
  if (website) body.website = website
  if (venue.insee) body.insee = venue.insee
  if (venue.latitude !== null) body.latitude = venue.latitude
  if (venue.longitude !== null) body.longitude = venue.longitude
  return body
}

/** The new venues of the kept performances, to create before the show (POST venues/). */
export function newVenueBodies(values: ShowValues): VenueBody[] {
  const seen = new Set<string>()
  const bodies: VenueBody[] = []
  for (const { venue } of keptPerformances(values)) {
    if (!venue || venue.known || seen.has(venue.id)) continue
    seen.add(venue.id)
    bodies.push(venueBody(venue))
  }
  return bodies
}

export interface PerformanceBody {
  id: string
  venue_id: string
  hall?: string
  starts_on?: string
  starts_at?: string
  ends_at?: string
  timezone: string
}

export interface ShowBody {
  id: string
  type: 'show'
  title: string
  synopsis?: string
  details: Record<string, unknown>
  performances: PerformanceBody[]
  datatourisme_uuid?: string
}

/** "20:30" → "20:30:00": the shape the server sends back. */
const withSeconds = (time: string) => (time.length === 5 ? `${time}:00` : time)

/** A performance as sent: only the fields typed; the browser's time zone for a typed one. */
export function performanceBody(
  p: PerformanceValues,
  zone = Intl.DateTimeFormat().resolvedOptions().timeZone,
): PerformanceBody {
  const hall = p.hall.trim()
  return {
    id: p.id,
    venue_id: p.venue!.id,
    ...(hall ? { hall } : {}),
    ...(p.date ? { starts_on: p.date } : {}),
    ...(p.startsAt ? { starts_at: withSeconds(p.startsAt) } : {}),
    ...(p.endsAt ? { ends_at: withSeconds(p.endsAt) } : {}),
    timezone: p.timezone ?? zone,
  }
}

/** The POST works/ body: only the fields typed, the names of the kind. */
export function toShowBody(
  values: ShowValues,
  zone = Intl.DateTimeFormat().resolvedOptions().timeZone,
): ShowBody {
  const details: Record<string, unknown> = {}
  if (values.kind) details.kind = values.kind
  for (const role of SHOW_ROLES) {
    const names = namesOf(values, role)
    if (names.length) details[role] = names
  }
  const company = values.company.trim()
  if (company) details.company = company
  const minutes = durationMinutes(values)
  if (minutes !== null) details.duration_minutes = minutes
  const url = values.url.trim()
  if (url) details.url = url
  const body: ShowBody = {
    id: values.id,
    type: 'show',
    title: values.title.trim(),
    details,
    performances: keptPerformances(values).map((p) => performanceBody(p, zone)),
  }
  const synopsis = values.synopsis.trim()
  if (synopsis) body.synopsis = synopsis
  if (values.datatourismeUuid) body.datatourisme_uuid = values.datatourismeUuid
  return body
}
