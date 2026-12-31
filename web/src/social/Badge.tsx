import { useTranslation } from 'react-i18next'

/**
 * A count waiting for my answer (recommendations by default, or friend requests); its text is
 * read out, the bubble is not.
 */
export function Badge({ count, label }: { count: number; label?: 'friendRequests' }) {
  const { t } = useTranslation()
  if (count <= 0) return null
  return (
    <>
      <span className="badge" aria-hidden="true">
        {count > 99 ? '99+' : count}
      </span>
      <span className="visually-hidden">{`, ${label === 'friendRequests' ? t('social.friendRequests.pending', { count }) : t('social.inbox.pending', { count })}`}</span>
    </>
  )
}
