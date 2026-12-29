import { http, HttpResponse } from 'msw'
import { createApiClient } from '../api/client'
import { freshDB, makeEntry } from '../test/fixtures'
import { API, server } from '../test/server'
import { EntriesRepository } from './repository'

const client = createApiClient(API)

function syncRoute(pages: (url: URL) => Response | Promise<Response>) {
  const urls: string[] = []
  server.use(
    http.get(`${API}/entries/`, ({ request }) => {
      const url = new URL(request.url)
      urls.push(url.search)
      return pages(url)
    }),
  )
  return urls
}

describe('EntriesRepository', () => {
  it('pulls everything, page by page, then only what changed since the cursor', async () => {
    const a = makeEntry({ id: 'a' })
    const b = makeEntry({ id: 'b' })
    const c = makeEntry({ id: 'c' })
    let round = 1
    const urls = syncRoute((url) => {
      if (round === 1) {
        return url.searchParams.get('after')
          ? HttpResponse.json({ results: [b], cursor: 'T2', next: null })
          : HttpResponse.json({ results: [a], cursor: 'T1', next: 'page2' })
      }
      return HttpResponse.json({ results: [c, { ...a, deleted: true }], cursor: 'T3', next: null })
    })
    const repository = new EntriesRepository(client, freshDB())
    await repository.start()
    expect(
      repository
        .getState()
        .entries?.map((e) => e.id)
        .sort(),
    ).toEqual(['a', 'b'])

    round = 2
    await repository.sync()
    expect(urls).toEqual(['', '?after=page2', '?since=T2'])
    expect(
      repository
        .getState()
        .entries?.map((e) => e.id)
        .sort(),
    ).toEqual(['b', 'c'])
  })

  it('shows the cache before the network answers, and survives a reload', async () => {
    const open = freshDB()
    syncRoute(() =>
      HttpResponse.json({ results: [makeEntry({ id: 'a' })], cursor: 'T1', next: null }),
    )
    await new EntriesRepository(client, open).start()

    let release: () => void = () => {}
    const blocked = new Promise<void>((resolve) => (release = resolve))
    const urls = syncRoute(async () => {
      await blocked
      return HttpResponse.json({ results: [], cursor: 'T1', next: null })
    })
    const reloaded = new EntriesRepository(client, open)
    const started = reloaded.start()
    await vi.waitFor(() => expect(reloaded.getState().entries?.map((e) => e.id)).toEqual(['a']))
    expect(reloaded.getState().syncing).toBe(true)
    release()
    await started
    expect(urls).toEqual(['?since=T1'])
  })

  it('starts again from the previous cursor when a sync is interrupted', async () => {
    const open = freshDB()
    const repository = new EntriesRepository(client, open)
    syncRoute(() =>
      HttpResponse.json({ results: [makeEntry({ id: 'a' })], cursor: 'T1', next: null }),
    )
    await repository.start()

    const urls = syncRoute((url) =>
      url.searchParams.get('after')
        ? HttpResponse.error()
        : HttpResponse.json({ results: [makeEntry({ id: 'b' })], cursor: 'T2', next: 'p2' }),
    )
    await repository.sync()
    expect(repository.getState().error).toBeTruthy()
    expect(repository.getState().entries?.map((e) => e.id)).toEqual(['a']) // still shown

    await repository.sync()
    expect(urls).toEqual(['?since=T1', '?after=p2', '?since=T1', '?after=p2'])
  })

  it('runs one sync at a time', async () => {
    const urls = syncRoute(() => HttpResponse.json({ results: [], cursor: null, next: null }))
    const repository = new EntriesRepository(client, freshDB())
    await Promise.all([repository.sync(), repository.sync(), repository.sync()])
    expect(urls).toHaveLength(1)
  })

  it('saves with PUT and keeps the answer in the cache', async () => {
    syncRoute(() =>
      HttpResponse.json({ results: [makeEntry({ id: 'a' })], cursor: 'T1', next: null }),
    )
    let body: unknown = null
    server.use(
      http.put(`${API}/entries/a/`, async ({ request }) => {
        body = await request.json()
        return HttpResponse.json(makeEntry({ id: 'a', status: 'finished' }))
      }),
    )
    const repository = new EntriesRepository(client, freshDB())
    await repository.start()
    await repository.save('a', {
      work_id: 'w',
      status: 'finished',
      review: '',
      shared_note: '',
      quote: '',
    })
    expect(body).toMatchObject({ work_id: 'w', status: 'finished' })
    expect(repository.getState().entries?.[0]?.status).toBe('finished')
  })

  it('deletes, and treats an entry already gone as deleted', async () => {
    syncRoute(() =>
      HttpResponse.json({
        results: [makeEntry({ id: 'a' }), makeEntry({ id: 'b' })],
        cursor: 'T1',
        next: null,
      }),
    )
    server.use(
      http.delete(`${API}/entries/a/`, () => new HttpResponse(null, { status: 204 })),
      http.delete(`${API}/entries/b/`, () =>
        HttpResponse.json({ detail: 'Not found.', code: 'not_found' }, { status: 404 }),
      ),
    )
    const repository = new EntriesRepository(client, freshDB())
    await repository.start()
    await repository.remove('a')
    await repository.remove('b')
    expect(repository.getState().entries).toEqual([])
  })

  it('forgets everything on logout, including a sync still running', async () => {
    const open = freshDB()
    let release: () => void = () => {}
    const blocked = new Promise<void>((resolve) => (release = resolve))
    syncRoute(async () => {
      await blocked
      return HttpResponse.json({ results: [makeEntry({ id: 'a' })], cursor: 'T1', next: null })
    })
    const repository = new EntriesRepository(client, open)
    const running = repository.sync()
    await vi.waitFor(() => expect(repository.getState().syncing).toBe(true))
    await repository.clear()
    release()
    await running
    expect(repository.getState().entries).toBeNull()

    const urls = syncRoute(() => HttpResponse.json({ results: [], cursor: null, next: null }))
    const next = new EntriesRepository(client, open)
    await next.start()
    expect(next.getState().entries).toEqual([])
    expect(urls).toEqual(['']) // no cursor left: everything again
  })
})
