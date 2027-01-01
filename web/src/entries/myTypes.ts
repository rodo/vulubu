import { useAuthStatus } from '../auth/context'
import { useMe } from '../auth/useMe'
import type { components } from '../api/schema'
import { SUPPORTED_WORK_TYPES, type SupportedWorkType } from '../api/types'

type ServerWorkType = components['schemas']['WorkTypeEnum']

/** Every kind of works of the server, in the catalogue's order (the order by default). */
export const CATALOG_ORDER: readonly ServerWorkType[] = ['book', 'film', 'series', 'video', 'show']

function isSupported(type: string): type is SupportedWorkType {
  return (SUPPORTED_WORK_TYPES as readonly string[]).includes(type)
}

/**
 * Issue #166: the types this app knows, in my order (`work_types_order`, null for the
 * catalogue's). A type the app does not know is left out; a known one missing goes at the end.
 */
export function orderedTypes(order: readonly string[] | null | undefined): SupportedWorkType[] {
  const mine = [...new Set((order ?? []).filter(isSupported))]
  return [...mine, ...SUPPORTED_WORK_TYPES.filter((type) => !mine.includes(type))]
}

/**
 * Issue #146: the kinds of works of my vulubu that this app shows, in my order (issue #166).
 * Every type until I choose (`work_types` null); shows stay as chosen on Android (#107).
 */
export function myTypesOf(
  chosen: readonly string[] | null | undefined,
  order?: readonly string[] | null,
): readonly SupportedWorkType[] {
  const all = orderedTypes(order)
  if (!chosen) return all
  const mine = all.filter((type) => chosen.includes(type))
  // Only shows chosen (on Android): this app has none of them, so it shows every type.
  return mine.length > 0 ? mine : all
}

export function useMyTypes(): readonly SupportedWorkType[] {
  const status = useAuthStatus()
  const me = useMe(status === 'authenticated')
  return myTypesOf(me.data?.work_types, me.data?.work_types_order)
}

/**
 * Issue #166: the whole order to save once this app reordered its types: they take the places of
 * the types it knows in the saved order; the others (shows) keep theirs.
 */
export function orderToSave(
  next: readonly SupportedWorkType[],
  saved: readonly string[] | null | undefined,
): ServerWorkType[] {
  const full = saved && saved.length > 0 ? (saved as ServerWorkType[]) : [...CATALOG_ORDER]
  const queue = [...next]
  const merged = full.map((type) => (isSupported(type) ? (queue.shift() ?? type) : type))
  return [...new Set([...merged, ...queue])]
}

/** Moves the type at `from` to `to` (drag and drop, "Move up" / "Move down"). */
export function moved<T>(list: readonly T[], from: number, to: number): T[] {
  const next = [...list]
  const [item] = next.splice(from, 1)
  if (item === undefined || to < 0 || to > list.length - 1) return [...list]
  next.splice(to, 0, item)
  return next
}

/**
 * The choice to save from this app: the web types chosen, and shows as they were (enabled
 * until chosen otherwise on Android).
 */
export function withShows(
  web: readonly SupportedWorkType[],
  previous: readonly string[] | null | undefined,
): ('book' | 'film' | 'series' | 'video' | 'show')[] {
  const keepShows = !previous || previous.includes('show')
  return [...web, ...(keepShows ? (['show'] as const) : [])]
}
