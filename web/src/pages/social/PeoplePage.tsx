import { useQuery } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useSearchParams } from 'react-router'
import { Avatar } from '../../components/Avatar'
import { Field } from '../../components/Field'
import { useApiClient } from '../../entries/context'
import { errorMessage } from '../../errors'
import { searchUsers } from '../../social/api'
import { FollowButton } from '../../social/FollowButton'

const DEBOUNCE_MS = 400

/** Find people by the start of their pseudo (2 characters at least), then follow them. */
export function PeoplePage() {
  const { t } = useTranslation()
  const client = useApiClient()
  const [params, setParams] = useSearchParams()
  const searched = (params.get('q') ?? '').trim()
  const [text, setText] = useState(searched)

  useEffect(() => {
    const timer = setTimeout(() => {
      const wanted = text.trim()
      if (wanted !== searched) setParams(wanted ? { q: wanted } : {}, { replace: true })
    }, DEBOUNCE_MS)
    return () => clearTimeout(timer)
  }, [text, searched, setParams])

  const result = useQuery({
    queryKey: ['people', searched.toLowerCase()],
    queryFn: () => searchUsers(client, searched),
    enabled: searched.length >= 2,
    staleTime: 30_000,
  })

  return (
    <section className="people">
      <h1>{t('social.people.title')}</h1>
      <form role="search" onSubmit={(event) => event.preventDefault()}>
        <Field
          label={t('social.people.search')}
          hint={t('social.people.hint')}
          type="search"
          value={text}
          autoComplete="off"
          autoCapitalize="none"
          onChange={(event) => setText(event.target.value)}
        />
      </form>
      {result.isFetching && <p role="status">{t('common.loading')}</p>}
      {result.isError && (
        <p className="form-error" role="alert">
          {errorMessage(result.error, t)}
        </p>
      )}
      {result.data &&
        (result.data.length === 0 ? (
          <p className="empty">{t('social.people.none')}</p>
        ) : (
          <ul className="people-list" aria-label={t('social.people.results')}>
            {result.data.map((user) => (
              <li key={user.pseudo} className="person">
                <Link to={`/users/${encodeURIComponent(user.pseudo)}`} className="person-link">
                  <Avatar pseudo={user.pseudo} url={user.avatar_url} />
                  <span>
                    <span className="person-pseudo">{user.pseudo}</span>
                    {user.bio && <span className="hint person-bio">{user.bio}</span>}
                  </span>
                </Link>
                <FollowButton pseudo={user.pseudo} following={user.is_following} />
              </li>
            ))}
          </ul>
        ))}
    </section>
  )
}
