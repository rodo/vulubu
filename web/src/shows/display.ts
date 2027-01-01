import { formatDate, todayIso } from '../dates'
import type { Work } from '../entries/types'
import type { components } from '../api/schema'
import { rolesFor, SHOW_KINDS, SHOW_ROLES, type ShowKind, type ShowRole } from './form'

/* Issue #107: a show as screens 5, 6 and 11 show it (ShowBlock.kt in the Android app). */

export type Performance = components['schemas']['Performance']

// `Work.details` is untyped in the schema: the fields of a show the web app reads.
export interface ShowDetails {
  kind?: string | null
  playwrights?: string[]
  directors?: string[]
  cast_members?: string[]
  performers?: string[]
  opening_acts?: string[]
  company?: string | null
  duration_minutes?: number | null
  url?: string | null
}

export function showDetails(work: Work): ShowDetails | null {
  return work.type === 'show' ? (work.details as ShowDetails) : null
}

/** The kind, when the app knows it. */
export function showKind(details: ShowDetails): ShowKind | null {
  return SHOW_KINDS.find((kind) => kind === details.kind) ?? null
}

export function namesOf(details: ShowDetails, role: ShowRole): string[] {
  return details[role] ?? []
}

/** The roles credited, in the order of the form, with their names. */
export function credits(details: ShowDetails): [ShowRole, string[]][] {
  return SHOW_ROLES.map((role): [ShowRole, string[]] => [role, namesOf(details, role)]).filter(
    ([, names]) => names.length > 0,
  )
}

/** OEU-18: what a reader may still fill: the empty roles of the kind, the company, the URL. */
export interface MissingShowFields {
  roles: ShowRole[]
  company: boolean
  url: boolean
}

export function missingShowFields(work: Work): MissingShowFields | null {
  const details = showDetails(work)
  if (!details) return null
  const missing = {
    roles: rolesFor(showKind(details) ?? '').filter((role) => !namesOf(details, role).length),
    company: !details.company?.trim(),
    url: !details.url?.trim(),
  }
  return missing.roles.length || missing.company || missing.url ? missing : null
}

/** Upcoming first (soonest first), then the past ones (latest first), then the undated. */
export function orderedPerformances(
  performances: readonly Performance[],
  today = todayIso(),
): Performance[] {
  const time = (p: Performance) => p.starts_at ?? ''
  const dated = performances.filter((p) => p.starts_on)
  const upcoming = dated
    .filter((p) => p.starts_on! >= today)
    .sort((a, b) => a.starts_on!.localeCompare(b.starts_on!) || time(a).localeCompare(time(b)))
  const past = dated
    .filter((p) => p.starts_on! < today)
    .sort((a, b) => b.starts_on!.localeCompare(a.starts_on!) || time(b).localeCompare(time(a)))
  return [...upcoming, ...past, ...performances.filter((p) => !p.starts_on)]
}

/** "20:30:00" → "20:30". */
const hhmm = (time: string) => time.slice(0, 5)

/** The venue, its town and the hall. */
export function placeText(performance: Performance): string {
  const { venue, hall } = performance
  return [venue.name, venue.city, hall].filter(Boolean).join(', ')
}

/** The date, and the times when known ("12 Mar 2027 20:30–22:00"). */
export function whenText(performance: Performance, locale: string): string | null {
  if (!performance.starts_on) return null
  const start = performance.starts_at ? hhmm(performance.starts_at) : null
  const end = start && performance.ends_at ? hhmm(performance.ends_at) : null
  const times = start ? (end ? `${start}–${end}` : start) : null
  return [formatDate(performance.starts_on, locale), times].filter(Boolean).join(' ')
}

/** A performance on one line: where, when. */
export function performanceText(performance: Performance, locale: string): string {
  return [placeText(performance), whenText(performance, locale)].filter(Boolean).join(' · ')
}

/**
 * The end date a performance proposes in the entry form: its date, if it is past or today
 * (decision 33: proposed, never imposed).
 */
export function proposedEndDate(performance: Performance | undefined, today = todayIso()) {
  const date = performance?.starts_on
  return date && date <= today ? date : null
}
