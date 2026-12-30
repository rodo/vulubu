import { openDB } from 'idb'
import { openEntriesDB, readEntries } from './db'

describe('the local copy of my entries', () => {
  it('renames the old "followers" level to "friends" (decision 34)', async () => {
    const name = 'vulubu-upgrade-test'
    const v1 = await openDB(name, 1, {
      upgrade(db) {
        db.createObjectStore('entries', { keyPath: 'id' })
        db.createObjectStore('meta')
      },
    })
    await v1.put('entries', { id: 'a', visibility: 'followers' })
    await v1.put('entries', { id: 'b', visibility: 'public' })
    await v1.put('meta', 'cursor-1', 'entries.cursor')
    v1.close()

    const db = await openEntriesDB(name)
    const rows = await readEntries(db)
    expect(rows.map((e) => [e.id, e.visibility])).toEqual([
      ['a', 'friends'],
      ['b', 'public'],
    ])
    expect(await db.get('meta', 'entries.cursor')).toBe('cursor-1') // no full sync needed
    db.close()
  })
})
