import type { WorkType } from './types'

/** The hue of each type, as on Android (ui/common/Artwork.kt). */
const HUES: Record<WorkType, number> = { book: 28, film: 222, series: 152, video: 280, show: 340 }

/** Java's String.hashCode, so a title gets the same shade as on Android. */
function hashCode(text: string): number {
  let hash = 0
  for (let i = 0; i < text.length; i++) hash = (Math.imul(31, hash) + text.charCodeAt(i)) | 0
  return hash
}

export function generatedColor(type: WorkType, title: string): string {
  const shade = (hashCode(title) & 0x7fffffff) % 5
  return `hsl(${HUES[type]} 45% ${28 + shade * 5}%)`
}
