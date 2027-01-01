import type { components } from './schema'

/** Work types the web app knows how to show (sent in `X-Vulubu-Types`): the server hides the
 *  others. Shows since #107. */
export const SUPPORTED_WORK_TYPES = [
  'book',
  'film',
  'series',
  'video',
  'show',
] as const satisfies readonly components['schemas']['WorkTypeEnum'][]

export type SupportedWorkType = (typeof SUPPORTED_WORK_TYPES)[number]
