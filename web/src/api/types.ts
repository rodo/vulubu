import type { components } from './schema'

/** Work types the web app knows how to show (sent in `X-Vulubu-Types`).
 *  `show` is added with the shows step (#107): until then the server hides them. */
export const SUPPORTED_WORK_TYPES = [
  'book',
  'film',
  'series',
  'video',
] as const satisfies readonly components['schemas']['WorkTypeEnum'][]

export type SupportedWorkType = (typeof SUPPORTED_WORK_TYPES)[number]
