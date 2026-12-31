import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Link, useParams, useSearchParams } from 'react-router'
import { ApiError } from '../../api/client'
import { type SupportedWorkType } from '../../api/types'
import { Avatar } from '../../components/Avatar'
import { PagedList } from '../../components/PagedList'
import { formatDate } from '../../dates'
import { useApiClient } from '../../entries/context'
import { useMyTypes } from '../../entries/myTypes'
import { errorMessage } from '../../errors'
import { fetchProfile, userEntriesPage, type PublicProfile } from '../../social/api'
import { BlockButton } from '../../social/BlockButton'
import { FollowButton } from '../../social/FollowButton'
import { FriendButton } from '../../social/FriendButton'
import { ReportButton } from '../../social/ReportForm'
import { SharedEntryCard } from '../../social/SharedEntryCard'
import { usePagedEntries } from '../../social/usePaged'

/** SOC-4: a user's profile and visible entries, by type; follow (SOC-1), friends (SOC-11). */
export function UserPage() {
  const { pseudo = '' } = useParams()
  const { t } = useTranslation()
  const client = useApiClient()
  const profile = useQuery({
    // The pseudo is case-insensitive.
    queryKey: ['profile', pseudo.toLowerCase()],
    queryFn: () => fetchProfile(client, pseudo),
    retry: (count, error) => !(error instanceof ApiError && error.status === 404) && count < 2,
  })
  if (profile.isPending) return <p role="status">{t('common.loading')}</p>
  if (profile.isError) {
    const missing = profile.error instanceof ApiError && profile.error.status === 404
    return (
      <section>
        <h1>{missing ? t('social.user.notFound') : errorMessage(profile.error, t)}</h1>
        <Link to="/people">{t('social.people.title')}</Link>
      </section>
    )
  }
  return <UserProfile profile={profile.data} />
}

function UserProfile({ profile }: { profile: PublicProfile }) {
  const { t, i18n } = useTranslation()
  const client = useApiClient()
  const [params, setParams] = useSearchParams()
  const raw = params.get('type')
  // Issue #146: the kinds of works of my vulubu (the server counts the others 0).
  const mine = useMyTypes()
  const type = mine.includes(raw as SupportedWorkType) ? (raw as SupportedWorkType) : null
  const entries = usePagedEntries(['user-entries', profile.pseudo.toLowerCase(), type], (cursor) =>
    userEntriesPage(client, profile.pseudo, type, cursor),
  )
  const counts = profile.entry_counts as Record<SupportedWorkType, number | undefined>
  const total = mine.reduce((sum, value) => sum + (counts[value] ?? 0), 0)

  return (
    <section className="user-page">
      <div className="user-head">
        <Avatar pseudo={profile.pseudo} url={profile.avatar_url} size={4} />
        <div>
          <h1>{profile.pseudo}</h1>
          <p className="hint">
            {t('social.user.joined', {
              date: formatDate(profile.date_joined.slice(0, 10), i18n.language),
            })}
          </p>
          <p className="hint">
            {t('social.user.friends', { count: profile.friends_count })} ·{' '}
            {t('social.user.followers', { count: profile.followers_count })} ·{' '}
            {t('social.user.following', { count: profile.following_count })}
          </p>
        </div>
      </div>
      {profile.bio && <p className="prose">{profile.bio}</p>}
      {profile.is_me ? (
        <p className="hint">{t('social.user.isMe')}</p>
      ) : (
        <div className="user-actions">
          {profile.is_blocked ? (
            <p className="hint">{t('social.user.blocked')}</p>
          ) : (
            <>
              <FollowButton pseudo={profile.pseudo} following={profile.is_following} />
              {/* SOC-11 */}
              <FriendButton profile={profile} />
            </>
          )}
          {/* SOC-8: block and report the account, from its page. */}
          <BlockButton pseudo={profile.pseudo} blocked={profile.is_blocked} />
          <ReportButton target={{ pseudo: profile.pseudo }} label={t('social.report.user')} />
        </div>
      )}

      <div className="tabs" role="group" aria-label={t('entries.typeFilter')}>
        {[null, ...mine].map((value) => (
          <button
            key={value ?? 'all'}
            type="button"
            className="tab"
            aria-pressed={value === type}
            onClick={() => setParams(value ? { type: value } : {}, { replace: true })}
          >
            {t(`entries.types.${value ?? 'all'}`)} ({value ? (counts[value] ?? 0) : total})
          </button>
        ))}
      </div>
      <PagedList
        query={entries}
        label={t('social.user.entries', { pseudo: profile.pseudo })}
        render={(entry) => (
          <SharedEntryCard entry={entry} showAuthor={false} quickAdd={!profile.is_me} />
        )}
        empty={<p>{t('social.user.noEntries')}</p>}
      />
    </section>
  )
}
