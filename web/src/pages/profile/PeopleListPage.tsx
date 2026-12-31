import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { Avatar } from '../../components/Avatar'
import { useApiClient } from '../../entries/context'
import { errorMessage } from '../../errors'
import { fetchPeople, type PeopleList } from '../../profile/api'
import { BlockButton } from '../../social/BlockButton'
import { FollowButton } from '../../social/FollowButton'

/**
 * My friends (each opens their page, where the friendship ends), my following, my followers
 * (with Follow), or the accounts I blocked (with Unblock).
 */
export function PeopleListPage({ list }: { list: PeopleList }) {
  const { t } = useTranslation()
  const client = useApiClient()
  const people = useQuery({
    queryKey: ['people-list', list],
    queryFn: () => fetchPeople(client, list),
    staleTime: 0,
  })
  const title = t(`profile.lists.${list}.title`)

  return (
    <section className="people">
      <Link to="/profile" className="back">
        {t('profile.back')}
      </Link>
      <h1>{title}</h1>
      {people.isPending && <p role="status">{t('common.loading')}</p>}
      {people.isError && (
        <div className="banner" role="alert">
          <p>{errorMessage(people.error, t)}</p>
          <button type="button" className="link" onClick={() => void people.refetch()}>
            {t('common.retry')}
          </button>
        </div>
      )}
      {people.data &&
        (people.data.length === 0 ? (
          <p className="empty">{t(`profile.lists.${list}.empty`)}</p>
        ) : (
          <ul className="people-list" aria-label={title}>
            {people.data.map((user) => (
              <li key={user.pseudo} className="person">
                <Link to={`/users/${encodeURIComponent(user.pseudo)}`} className="person-link">
                  <Avatar pseudo={user.pseudo} url={user.avatar_url} />
                  <span>
                    <span className="person-pseudo">{user.pseudo}</span>
                    {user.bio && <span className="hint person-bio">{user.bio}</span>}
                  </span>
                </Link>
                {list === 'blocked' ? (
                  <BlockButton pseudo={user.pseudo} blocked onDone={() => void people.refetch()} />
                ) : (
                  list !== 'friends' && (
                    <FollowButton pseudo={user.pseudo} following={user.is_following} />
                  )
                )}
              </li>
            ))}
          </ul>
        ))}
    </section>
  )
}
