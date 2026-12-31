import { useAuthStatus } from '../auth/context'
import { useMe } from '../auth/useMe'
import { SUPPORTED_WORK_TYPES, type SupportedWorkType } from '../api/types'

/**
 * Issue #146: the kinds of works of my vulubu that this app shows, in the catalogue's order.
 * Every type until I choose (`work_types` null); shows stay as chosen on Android (#107).
 */
export function myTypesOf(
  chosen: readonly string[] | null | undefined,
): readonly SupportedWorkType[] {
  if (!chosen) return SUPPORTED_WORK_TYPES
  const mine = SUPPORTED_WORK_TYPES.filter((type) => chosen.includes(type))
  // Only shows chosen (on Android): this app has none of them, so it shows every type.
  return mine.length > 0 ? mine : SUPPORTED_WORK_TYPES
}

export function useMyTypes(): readonly SupportedWorkType[] {
  const status = useAuthStatus()
  const me = useMe(status === 'authenticated')
  return myTypesOf(me.data?.work_types)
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
