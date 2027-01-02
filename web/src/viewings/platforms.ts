import type { components } from '../api/schema'
import type { WorkType } from '../entries/types'

export type StreamingPlatform = components['schemas']['StreamingPlatformEnum']

/**
 * Issue #139: where a film or a series was watched, in the order of the menus. The same list as
 * `StreamingPlatform` on the server and in Android's `:core`: adding one is a line in each, plus
 * the migration of the server's constraint. Brand names are not translated, except "other".
 */
export const STREAMING_PLATFORMS: readonly StreamingPlatform[] = [
  'netflix',
  'prime_video',
  'disney_plus',
  'apple_tv',
  'canal_plus',
  'max',
  'paramount_plus',
  'arte',
  'france_tv',
  'mubi',
  'other',
]

const BRANDS: Record<Exclude<StreamingPlatform, 'other'>, string> = {
  netflix: 'Netflix',
  prime_video: 'Prime Video',
  disney_plus: 'Disney+',
  apple_tv: 'Apple TV+',
  canal_plus: 'Canal+',
  max: 'Max',
  paramount_plus: 'Paramount+',
  arte: 'arte.tv',
  france_tv: 'france.tv',
  mubi: 'MUBI',
}

/** The brand, or "Other" in the app's language. */
export function platformLabel(platform: StreamingPlatform, other: string): string {
  return platform === 'other' ? other : BRANDS[platform]
}

/** The work types a viewing exists for. */
export function hasViewings(type: WorkType): boolean {
  return type === 'film' || type === 'series'
}
