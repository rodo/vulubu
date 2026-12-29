import type { TFunction } from 'i18next'
import type { EntryStatus, WorkType } from './types'

/** FIC-3: "to read" for a book, "to watch" otherwise; "read / seen", with the French
 *  agreement ("vu", "vue"): whole labels, never concatenated (docs/pwa.md § 4). */
export function statusLabel(t: TFunction, status: EntryStatus, type: WorkType): string {
  switch (status) {
    case 'planned':
      return type === 'book' ? t('status.planned_book') : t('status.planned_watch')
    case 'in_progress':
      return t('status.in_progress')
    case 'finished':
      if (type === 'book') return t('status.finished_book')
      return type === 'series' || type === 'video'
        ? t('status.finished_feminine')
        : t('status.finished_watch')
    case 'abandoned':
      return t('status.abandoned')
  }
}

/** The quick status filter of a type tab (CLA-1): "to read" on Books, "to watch" elsewhere. */
export function plannedFilterLabel(t: TFunction, type: WorkType | null): string {
  if (type === 'book') return t('status.planned_book')
  if (type === null) return t('status.planned_any')
  return t('status.planned_watch')
}

export function finishedFilterLabel(t: TFunction, type: WorkType | null): string {
  if (type === 'book') return t('status.finished_filter_book')
  if (type === null) return t('status.finished_filter_any')
  return t('status.finished_filter_watch')
}
