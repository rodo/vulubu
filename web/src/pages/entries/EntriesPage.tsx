import { useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useSearchParams } from 'react-router'
import { useEntriesRepository, useEntriesState } from '../../entries/context'
import { finishedFilterLabel, plannedFilterLabel } from '../../entries/labels'
import {
  ALL_TYPES,
  applyQuery,
  bookKindsOf,
  DEFAULT_QUERY,
  filterCount,
  loadTypes,
  saveTypes,
  showsBooks,
  singleType,
  SORTS,
  tagsOf,
  yearsOf,
  type EntryQuery,
  type EntrySort,
  withinMine,
} from '../../entries/query'
import { useMyTypes } from '../../entries/myTypes'
import { STATUSES, type BookKind, type EntryStatus, type WorkType } from '../../entries/types'
import { TypeToggles } from './TypeToggles'
import { errorMessage } from '../../errors'
import { EntryItem } from './EntryItem'

const LAYOUT_KEY = 'vulubu.entriesLayout'
type Layout = 'list' | 'grid'

/** The query lives in the URL: coming back from an entry keeps the sort and filters. The pressed
 *  types are kept in this browser instead (issue #96), across visits. */
function readQuery(params: URLSearchParams, types: readonly WorkType[]): EntryQuery {
  const number = (name: string) => Number(params.get(name)) || 0
  return {
    types,
    sort: (params.get('sort') as EntrySort | null) ?? 'date',
    status: (params.get('status') as EntryStatus | null) ?? null,
    year: number('year') || null,
    tag: params.get('tag'),
    minObjective: number('objective'),
    minPersonal: number('personal'),
    bookKind: (params.get('form') as BookKind | null) ?? null,
  }
}

function writeQuery(query: EntryQuery): URLSearchParams {
  const params = new URLSearchParams()
  if (query.sort !== 'date') params.set('sort', query.sort)
  if (query.status) params.set('status', query.status)
  if (query.year) params.set('year', String(query.year))
  if (query.tag) params.set('tag', query.tag)
  if (query.minObjective) params.set('objective', String(query.minObjective))
  if (query.minPersonal) params.set('personal', String(query.minPersonal))
  if (query.bookKind) params.set('form', query.bookKind)
  return params
}

/** CLA-1, CLA-2: "My entries", the home page of the web app. */
export function EntriesPage() {
  const { t, i18n } = useTranslation()
  const repository = useEntriesRepository()
  const { entries, synced, error } = useEntriesState()
  const [params, setParams] = useSearchParams()
  // `types=all` (a tag link): every type, so that the tagged entry is never hidden by the
  // stored types (issue #96). The parameter is dropped once read.
  const [types, setTypes] = useState<readonly WorkType[]>(() =>
    params.get('types') === 'all' ? ALL_TYPES : loadTypes(),
  )
  // Issue #146: my kinds of works only; my other entries are hidden, never deleted.
  const mine = useMyTypes()
  const query = readQuery(params, withinMine(types, mine))
  const [layout, setLayout] = useState<Layout>(() =>
    localStorage.getItem(LAYOUT_KEY) === 'grid' ? 'grid' : 'list',
  )

  useEffect(() => {
    void repository.start()
  }, [repository])

  useEffect(() => {
    if (!params.has('types')) return
    saveTypes(types)
    setParams(writeQuery(query), { replace: true })
  }, [params, types, query, setParams])

  const all = useMemo(
    () => (entries ?? []).filter((entry) => (mine as readonly string[]).includes(entry.work_type)),
    [entries, mine],
  )
  const shown = useMemo(() => applyQuery(all, query, i18n.language), [all, query, i18n.language])
  const ofType = useMemo(
    () => all.filter((entry) => query.types.includes(entry.work_type)),
    [all, query.types],
  )
  const years = useMemo(() => yearsOf(ofType), [ofType])
  const tags = useMemo(() => tagsOf(ofType, i18n.language), [ofType, i18n.language])
  const kinds = useMemo(() => bookKindsOf(ofType), [ofType])

  function update(patch: Partial<EntryQuery>) {
    const next = { ...query, ...patch }
    if (next.types !== types) {
      setTypes(next.types)
      saveTypes(next.types)
    }
    setParams(writeQuery(next), { replace: true })
  }

  function chooseLayout(next: Layout) {
    setLayout(next)
    localStorage.setItem(LAYOUT_KEY, next)
  }

  const count = filterCount(query)
  const single = singleType(query)
  const quick: (EntryStatus | null)[] = [null, 'planned', 'in_progress', 'finished']

  return (
    <section className="entries">
      <div className="entries-head">
        <h1>{t('entries.title')}</h1>
        <div className="layout-switch" role="group" aria-label={t('entries.layout.label')}>
          {(['list', 'grid'] as const).map((value) => (
            <button
              key={value}
              type="button"
              className="chip"
              aria-pressed={layout === value}
              onClick={() => chooseLayout(value)}
            >
              {t(`entries.layout.${value}`)}
            </button>
          ))}
        </div>
      </div>

      <TypeToggles query={query} types={mine} onChange={update} />

      <div className="chips" role="group" aria-label={t('entries.statusFilter')}>
        {quick.map((status) => (
          <button
            key={status ?? 'all'}
            type="button"
            className="chip"
            aria-pressed={query.status === status}
            onClick={() => update({ status })}
          >
            {status === null
              ? t('entries.allStatuses')
              : status === 'planned'
                ? plannedFilterLabel(t, single)
                : status === 'finished'
                  ? finishedFilterLabel(t, single)
                  : t('status.in_progress')}
          </button>
        ))}
      </div>

      <div className="entries-tools">
        <label>
          {t('entries.sort.label')}{' '}
          <select
            value={query.sort}
            onChange={(event) => update({ sort: event.target.value as EntrySort })}
          >
            {SORTS.map((sort) => (
              <option key={sort} value={sort}>
                {t(`entries.sort.${sort}`)}
              </option>
            ))}
          </select>
        </label>
        <details className="filters">
          <summary>
            {count ? t('entries.filters.titleCount', { count }) : t('entries.filters.title')}
          </summary>
          <div className="filters-grid">
            <label>
              {t('entries.filters.status')}
              <select
                value={query.status ?? ''}
                onChange={(event) =>
                  update({ status: (event.target.value || null) as EntryStatus | null })
                }
              >
                <option value="">{t('entries.allStatuses')}</option>
                {STATUSES.map((status) => (
                  <option key={status} value={status}>
                    {t(`entries.filters.statuses.${status}`)}
                  </option>
                ))}
              </select>
            </label>
            {years.length > 0 && (
              <label>
                {t('entries.filters.year')}
                <select
                  value={query.year ?? ''}
                  onChange={(event) => update({ year: Number(event.target.value) || null })}
                >
                  <option value="">{t('entries.filters.any')}</option>
                  {years.map((year) => (
                    <option key={year} value={year}>
                      {year}
                    </option>
                  ))}
                </select>
              </label>
            )}
            {tags.length > 0 && (
              <label>
                {t('entries.filters.tag')}
                <select
                  value={query.tag ?? ''}
                  onChange={(event) => update({ tag: event.target.value || null })}
                >
                  <option value="">{t('entries.filters.any')}</option>
                  {tags.map((tag) => (
                    <option key={tag} value={tag}>
                      {tag}
                    </option>
                  ))}
                </select>
              </label>
            )}
            {(['objective', 'personal'] as const).map((kind) => {
              const key = kind === 'objective' ? 'minObjective' : 'minPersonal'
              return (
                <label key={kind}>
                  {t(`entries.filters.min.${kind}`)}
                  <select
                    value={query[key]}
                    onChange={(event) => update({ [key]: Number(event.target.value) })}
                  >
                    <option value={0}>{t('entries.filters.any')}</option>
                    {[1, 2, 3, 4, 5].map((value) => (
                      <option key={value} value={value}>
                        {t('entries.filters.atLeast', { value })}
                      </option>
                    ))}
                  </select>
                </label>
              )
            })}
            {showsBooks(query) && kinds.length > 0 && (
              <label>
                {t('entries.filters.form')}
                <select
                  value={query.bookKind ?? ''}
                  onChange={(event) =>
                    update({ bookKind: (event.target.value || null) as BookKind | null })
                  }
                >
                  <option value="">{t('entries.filters.any')}</option>
                  {kinds.map((kind) => (
                    <option key={kind} value={kind}>
                      {t(`bookKinds.${kind}`)}
                    </option>
                  ))}
                </select>
              </label>
            )}
          </div>
          {count > 0 && (
            <button
              type="button"
              className="link"
              // The type buttons are not filters: resetting keeps them (issue #96).
              onClick={() => update({ ...DEFAULT_QUERY, types: query.types, sort: query.sort })}
            >
              {t('entries.filters.reset')}
            </button>
          )}
        </details>
      </div>

      {error !== null && (
        <p className="banner" role="alert">
          {t('entries.syncFailed', { reason: errorMessage(error, t) })}{' '}
          <button type="button" className="link" onClick={() => void repository.sync()}>
            {t('common.retry')}
          </button>
        </p>
      )}

      {entries === null || (!synced && all.length === 0) ? (
        <p role="status">{t('common.loading')}</p>
      ) : all.length === 0 ? (
        <div className="empty">
          <p>{t('entries.empty')}</p>
          {/* Issue #96: one type pressed preselects it; several leave the choice open. */}
          <Link to={single ? `/add?type=${single}` : '/add'} className="button">
            {t('add.title')}
          </Link>
        </div>
      ) : shown.length === 0 ? (
        <p className="empty">{t('entries.noMatch')}</p>
      ) : (
        <>
          <p className="hint" aria-live="polite">
            {t('entries.count', { count: shown.length })}
          </p>
          <ul className={`entry-list ${layout}`}>
            {shown.map((entry) => (
              <EntryItem key={entry.id} entry={entry} layout={layout} />
            ))}
          </ul>
        </>
      )}
    </section>
  )
}
