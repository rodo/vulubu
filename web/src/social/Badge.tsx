import { useTranslation } from 'react-i18next'

/** The count of pending recommendations; its text is read out, the bubble is not. */
export function Badge({ count }: { count: number }) {
  const { t } = useTranslation()
  if (count <= 0) return null
  return (
    <>
      <span className="badge" aria-hidden="true">
        {count > 99 ? '99+' : count}
      </span>
      <span className="visually-hidden">{`, ${t('social.inbox.pending', { count })}`}</span>
    </>
  )
}
