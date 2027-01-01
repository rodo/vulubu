import { useQuery } from '@tanstack/react-query'
import { useEffect, useMemo, useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useSearchParams } from 'react-router'
import type { TFunction } from 'i18next'
import { ApiError } from '../../api/client'
import { Artwork } from '../../components/Artwork'
import { Field } from '../../components/Field'
import { useApiClient, useMyEntries } from '../../entries/context'
import { useMyTypes } from '../../entries/myTypes'
import type { Work } from '../../entries/types'
import { errorMessage } from '../../errors'
import { useOnline } from '../../useOnline'
import {
  ADDABLE_TYPES,
  createFromCandidate,
  lookup,
  type AddableType,
  type Candidate,
  type LookupParams,
  type LookupResult,
} from '../../works/api'
import { isbnFromBarcode } from '../../scan/barcode'
import { Scanner } from '../../scan/Scanner'
import { ShowSearch } from './ShowSearch'
import { canScan } from '../../scan/support'
import { toIsbn13 } from '../../works/isbn'

/** Wait this long after the last key before searching: `works/lookup` allows 30 a minute. */
export const SEARCH_DEBOUNCE_MS = 700

/** The search lives in the URL: coming back from the manual form keeps the results. */
function readSearch(
  params: URLSearchParams,
  addable: readonly AddableType[],
): { type: AddableType; search: LookupParams | null } {
  const raw = params.get('type')
  const type = addable.includes(raw as AddableType) ? (raw as AddableType) : (addable[0] ?? 'book')
  const isbn = params.get('isbn')
  const url = params.get('url')
  const q = params.get('q')?.trim()
  const author = params.get('author')?.trim()
  if (type === 'book' && isbn) return { type, search: { type, isbn } }
  if (type === 'video') return { type, search: url ? { type, url } : null }
  // A show has its own search (title and town), see ShowSearch.
  if (type === 'show') return { type, search: null }
  if (q && q.length >= 2) return { type, search: { type, q, ...(author ? { author } : {}) } }
  return { type, search: null }
}

/** OEU-1 to OEU-6, OEU-11: choose a type, search, pick a result or type the work. */
export function AddWorkPage() {
  const { t } = useTranslation()
  const client = useApiClient()
  const online = useOnline()
  const navigate = useNavigate()
  const { entries } = useMyEntries()
  const [params, setParams] = useSearchParams()
  // Issue #146: only the kinds of works of my vulubu can be added; issue #166: in my order, the
  // first one chosen by default.
  const myTypes = useMyTypes()
  const addable: AddableType[] = myTypes.filter((value) =>
    (ADDABLE_TYPES as readonly string[]).includes(value),
  )
  const { type, search } = readSearch(params, addable)
  const [picking, setPicking] = useState(false)
  const [scanning, setScanning] = useState(false)
  const [notABook, setNotABook] = useState(false)
  const [pickError, setPickError] = useState<unknown>(null)

  const result = useQuery({
    queryKey: ['lookup', search],
    queryFn: () => lookup(client, search!),
    enabled: search !== null && online,
    staleTime: 5 * 60_000,
    retry: false,
  })

  // OEU-5 and SOC-9: which works are already in my list.
  const mine = useMemo(() => {
    const byWork = new Map<string, string>()
    for (const entry of entries ?? []) byWork.set(entry.work.id, entry.id)
    return byWork
  }, [entries])

  function setSearch(next: Record<string, string>) {
    setPickError(null)
    setNotABook(false)
    setParams({ type, ...next }, { replace: true })
  }

  /** OEU-3: a book code is searched as its ISBN; anything else is not a book (rule 3). */
  function scanned(text: string) {
    setScanning(false)
    const isbn = isbnFromBarcode(text)
    if (isbn) setSearch({ isbn })
    else setNotABook(true)
  }

  function open(workId: string, workType: string, work?: Work) {
    // Issue #17: a video already in my list opens my entry, not a second one.
    const entryId = workType === 'video' ? mine.get(workId) : undefined
    if (entryId) navigate(`/entries/${entryId}`)
    else navigate(`/entries/new?work=${workId}`, { state: work ? { work } : null })
  }

  async function pickCandidate(candidate: Candidate) {
    if (candidate.work_id) return open(candidate.work_id, candidate.type)
    setPicking(true)
    setPickError(null)
    try {
      const work = await createFromCandidate(client, candidate, search?.isbn ?? null)
      open(work.id, work.type, work)
    } catch (error) {
      setPickError(error)
      setPicking(false)
    }
  }

  const manualParams = new URLSearchParams({ type })
  if (search?.q) manualParams.set('title', search.q)
  if (search?.isbn) manualParams.set('isbn', search.isbn)

  return (
    <section className="add-work">
      <h1>{t('add.title')}</h1>
      <div className="tabs" role="group" aria-label={t('add.typeLabel')}>
        {addable.map((value) => (
          <button
            key={value}
            type="button"
            className="chip"
            aria-pressed={value === type}
            onClick={() => {
              setPickError(null)
              setParams({ type: value }, { replace: true })
            }}
          >
            {t(`entries.typeNames.${value}`)}
          </button>
        ))}
      </div>

      {type === 'show' ? (
        <ShowSearch
          initialTitle={params.get('q') ?? ''}
          initialCity={params.get('city') ?? ''}
          mine={mine}
          onSearch={setSearch}
          onOpen={(workId, work) => open(workId, 'show', work)}
        />
      ) : type === 'video' ? (
        <VideoSearch key="video" initial={params.get('url') ?? ''} onSearch={setSearch} />
      ) : (
        <>
          {/* Not remounted on a type change: what is typed stays, and is searched again. */}
          <TitleSearch
            type={type}
            initialTitle={params.get('q') ?? ''}
            initialAuthor={params.get('author') ?? ''}
            onSearch={setSearch}
          />
          {type === 'book' && (
            <IsbnSearch
              // Remounted on a new ISBN: a scanned one shows in the field.
              key={params.get('isbn') ?? ''}
              initial={params.get('isbn') ?? ''}
              onSearch={setSearch}
              onScan={
                canScan()
                  ? () => {
                      setNotABook(false)
                      setScanning(true)
                    }
                  : undefined
              }
            />
          )}
          {notABook && (
            <p className="form-error" role="alert">
              {t('scan.notABook')}
            </p>
          )}
          {scanning && <Scanner onCode={scanned} onClose={() => setScanning(false)} />}
        </>
      )}

      {!online && type !== 'show' && <p className="hint">{t('add.offline')}</p>}
      {result.isFetching && <p role="status">{t('add.searching')}</p>}
      {result.isError && (
        <p className="form-error" role="alert">
          {lookupErrorMessage(result.error, t)}
        </p>
      )}
      {result.data && !result.isFetching && (
        <Results
          type={type}
          result={result.data}
          mine={mine}
          disabled={picking || !online}
          onPickWork={(work) => open(work.id, work.type, work)}
          onPickCandidate={pickCandidate}
        />
      )}
      {picking && <p role="status">{t('add.opening')}</p>}
      {pickError !== null && (
        <p className="form-error" role="alert">
          {errorMessage(pickError, t)}
        </p>
      )}

      {type !== 'video' && type !== 'show' && (
        <p className="manual-link">
          <Link to={`/add/manual?${manualParams}`}>{t('add.manual')}</Link>
        </p>
      )}
    </section>
  )
}

/** The message of a failed search: the field's own message (an invalid ISBN or link), the
 *  rate limit in plain words, or the usual one. */
function lookupErrorMessage(error: unknown, t: TFunction): string {
  if (error instanceof ApiError) {
    if (error.code === 'throttled') return t('add.throttled')
    const first = Object.values(error.fieldErrors)[0]
    if (first) return first
  }
  return errorMessage(error, t)
}

function TitleSearch({
  type,
  initialTitle,
  initialAuthor,
  onSearch,
}: {
  type: AddableType
  initialTitle: string
  initialAuthor: string
  onSearch: (params: Record<string, string>) => void
}) {
  const { t } = useTranslation()
  const [title, setTitle] = useState(initialTitle)
  const [author, setAuthor] = useState(initialAuthor)
  const [searched, setSearched] = useState({
    type,
    title: initialTitle.trim(),
    author: initialAuthor.trim(),
  })

  function run() {
    // Only a book is searched by author too.
    const wanted = { type, title: title.trim(), author: type === 'book' ? author.trim() : '' }
    if (wanted.title.length < 2) return
    if (
      wanted.type === searched.type &&
      wanted.title === searched.title &&
      wanted.author === searched.author
    )
      return
    setSearched(wanted)
    onSearch(wanted.author ? { q: wanted.title, author: wanted.author } : { q: wanted.title })
  }

  // Searches once typing pauses, or after a change of type; the button searches at once.
  useEffect(() => {
    const timer = setTimeout(run, SEARCH_DEBOUNCE_MS)
    return () => clearTimeout(timer)
    // eslint-disable-next-line react-hooks/exhaustive-deps -- run reads the latest values
  }, [title, author, type])

  function submit(event: FormEvent) {
    event.preventDefault()
    run()
  }

  return (
    <form className="add-search" role="search" onSubmit={submit}>
      <Field
        label={t('add.titleField')}
        type="search"
        value={title}
        autoComplete="off"
        enterKeyHint="search"
        onChange={(event) => setTitle(event.target.value)}
      />
      {type === 'book' && (
        <Field
          label={t('add.authorField')}
          value={author}
          autoComplete="off"
          enterKeyHint="search"
          onChange={(event) => setAuthor(event.target.value)}
        />
      )}
      <button type="submit">{t('add.search')}</button>
    </form>
  )
}

function IsbnSearch({
  initial,
  onSearch,
  onScan,
}: {
  initial: string
  onSearch: (params: Record<string, string>) => void
  /** Absent without a usable camera: the button is hidden (OEU-3, rule 6). */
  onScan?: () => void
}) {
  const { t } = useTranslation()
  const [isbn, setIsbn] = useState(initial)
  const [invalid, setInvalid] = useState(false)

  function submit(event: FormEvent) {
    event.preventDefault()
    const isbn13 = toIsbn13(isbn)
    setInvalid(isbn13 === null)
    if (isbn13) onSearch({ isbn: isbn13 })
  }

  return (
    <form className="add-search" onSubmit={submit} noValidate>
      <Field
        label={t('add.isbnField')}
        hint={t('add.isbnHint')}
        error={invalid ? t('add.isbnInvalid') : undefined}
        value={isbn}
        inputMode="numeric"
        autoComplete="off"
        onChange={(event) => {
          setIsbn(event.target.value)
          setInvalid(false)
        }}
      />
      <div className="inline">
        <button type="submit" className="outline">
          {t('add.isbnSearch')}
        </button>
        {onScan && (
          <button type="button" onClick={onScan}>
            {t('scan.open')}
          </button>
        )}
      </div>
    </form>
  )
}

/** OEU-11: a video is added from its link only (pasted: iOS has no share target). */
function VideoSearch({
  initial,
  onSearch,
}: {
  initial: string
  onSearch: (params: Record<string, string>) => void
}) {
  const { t } = useTranslation()
  const [url, setUrl] = useState(initial)

  function submit(event: FormEvent) {
    event.preventDefault()
    if (url.trim()) onSearch({ url: url.trim() })
  }

  return (
    <form className="add-search" onSubmit={submit} noValidate>
      <Field
        label={t('add.videoField')}
        hint={t('add.videoHint')}
        type="url"
        value={url}
        autoComplete="off"
        onChange={(event) => setUrl(event.target.value)}
      />
      <button type="submit">{t('add.videoSearch')}</button>
    </form>
  )
}

interface Item {
  key: string
  view: Pick<Work, 'type' | 'title' | 'people' | 'artwork'>
  year: number | null
  workId: string | null
  pick: () => void
}

function Results({
  type,
  result,
  mine,
  disabled,
  onPickWork,
  onPickCandidate,
}: {
  type: AddableType
  result: LookupResult
  mine: Map<string, string>
  disabled: boolean
  onPickWork: (work: Work) => void
  onPickCandidate: (candidate: Candidate) => void
}) {
  const { t } = useTranslation()
  const local = new Set(result.local.map((work) => work.id))
  const items: Item[] = [
    ...result.local.map((work) => ({
      key: work.id,
      view: work,
      year: work.year ?? null,
      workId: work.id,
      pick: () => onPickWork(work),
    })),
    ...result.external
      // A provider result already catalogued and listed above.
      .filter((candidate) => !candidate.work_id || !local.has(candidate.work_id))
      .map((candidate) => ({
        key: `${candidate.provider}:${candidate.external_id}`,
        view: {
          type: candidate.type as Work['type'],
          title: candidate.title,
          people: candidate.people,
          artwork: {
            status: candidate.artwork_url ? 'ok' : 'none',
            url: candidate.artwork_url,
            thumbnail_url: candidate.artwork_url,
          } as Work['artwork'],
        },
        year: candidate.year,
        workId: candidate.work_id,
        pick: () => onPickCandidate(candidate),
      })),
  ]

  return (
    <section className="add-results" aria-label={t('add.results')}>
      {result.providers_failed && <p className="hint">{t('add.providersFailed')}</p>}
      {items.length === 0 ? (
        <p className="empty">{t(type === 'video' ? 'add.noVideo' : 'add.noResult')}</p>
      ) : (
        <ul className="results">
          {items.map((item) => (
            <li key={item.key}>
              <button type="button" className="result" onClick={item.pick} disabled={disabled}>
                <Artwork work={item.view} small />
                <span className="result-text">
                  <span className="result-title">{item.view.title}</span>
                  <span className="hint">
                    {[item.year, item.view.people.slice(0, 3).join(', ')]
                      .filter(Boolean)
                      .join(' · ')}
                  </span>
                  {item.workId && mine.has(item.workId) && (
                    <span className="badge">{t('add.inList')}</span>
                  )}
                </span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
