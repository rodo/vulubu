import type { Candidate } from '../works/api'
import {
  emptyShow,
  fromCandidate,
  isValidShow,
  knownVenue,
  newPerformance,
  newVenue,
  newVenueBodies,
  performanceProblems,
  rolesFor,
  showProblems,
  toShowBody,
  type ShowValues,
  type Venue,
} from './form'

const place = {
  street_address: '1 place du Théâtre',
  postal_code: '44000',
  city: 'Nantes',
  insee: '44109',
  country: 'FR',
  latitude: 47.21,
  longitude: -1.56,
}

function venue(patch: Partial<Venue> = {}): Venue {
  return {
    id: 'v-graslin',
    name: 'Théâtre Graslin',
    street_address: null,
    postal_code: null,
    city: 'Nantes',
    insee: '44109',
    country: 'FR',
    latitude: 47.21,
    longitude: -1.56,
    website: null,
    datatourisme_uuid: null,
    ...patch,
  }
}

function candidate(patch: Partial<Candidate> = {}): Candidate {
  return {
    type: 'show',
    provider: 'datatourisme',
    external_id: 'dt-1',
    title: 'Le Misanthrope',
    original_title: null,
    year: null,
    people: [],
    details: { kind: 'theatre', url: 'https://example.org/misanthrope', datatourisme_uuid: 'dt-1' },
    artwork_url: null,
    work_id: null,
    synopsis: 'Alceste hates flattery.',
    performances: [],
    contact_name: 'Théâtre Graslin',
    attribution: {
      source: 'DATAtourisme',
      license: 'Licence Ouverte',
      producer: 'Nantes Tourisme',
    },
    ...patch,
  }
}

/** A valid show: a title and one performance at a known venue. */
function show(patch: Partial<ShowValues> = {}): ShowValues {
  return {
    ...emptyShow('Le Misanthrope'),
    performances: [{ ...newPerformance(), venue: knownVenue(venue()) }],
    ...patch,
  }
}

describe('The show form (OEU-15)', () => {
  it('fills the form from a DATAtourisme result, one venue per address', () => {
    const form = fromCandidate(
      candidate({
        performances: [
          {
            starts_on: '2027-02-01',
            starts_at: '20:30:00',
            ends_at: '22:30:00',
            timezone: 'Europe/Paris',
            place,
            venue_id: null,
          },
          {
            starts_on: '2027-02-02',
            starts_at: '20:30:00',
            ends_at: null,
            timezone: 'Europe/Paris',
            place,
            venue_id: null,
          },
          {
            starts_on: '2027-03-01',
            starts_at: null,
            ends_at: null,
            timezone: 'Europe/Paris',
            place: { ...place, city: 'Angers', insee: '49007' },
            venue_id: 'v-quai',
          },
        ],
      }),
      new Map([['v-quai', venue({ id: 'v-quai', name: 'Le Quai', city: 'Angers' })]]),
    )
    expect(form.title).toBe('Le Misanthrope')
    expect(form.kind).toBe('theatre')
    expect(form.url).toBe('https://example.org/misanthrope')
    expect(form.datatourismeUuid).toBe('dt-1')
    expect(form.producer).toBe('Nantes Tourisme')
    expect(form.contactName).toBe('Théâtre Graslin')
    // The next date is kept; the others are to check.
    expect(form.performances.map((p) => p.included)).toEqual([true, false, false])
    expect(form.performances[0]).toMatchObject({ date: '2027-02-01', startsAt: '20:30' })
    expect(form.performances[0]!.endsAt).toBe('22:30')
    // Same address: the same new venue, to name once; a known venue elsewhere.
    const [first, second, third] = form.performances.map((p) => p.venue!)
    expect(first!.id).toBe(second!.id)
    expect(first).toMatchObject({ known: false, name: '', city: 'Nantes', insee: '44109' })
    expect(third).toMatchObject({ known: true, name: 'Le Quai' })
  })

  it('checks the next date to come, though the server lists a past one first', () => {
    const at = (starts_on: string) => ({
      starts_on,
      starts_at: null,
      ends_at: null,
      timezone: 'Europe/Paris',
      place,
      venue_id: null,
    })
    // Sorted by distance to today: yesterday before in three days.
    const dated = candidate({ performances: [at('2027-01-31'), at('2027-02-04')] })
    const form = fromCandidate(dated, new Map(), '2027-02-01')
    expect(form.performances.map((p) => p.included)).toEqual([false, true])
    // Only past dates: the first one.
    const past = fromCandidate(dated, new Map(), '2027-03-01')
    expect(past.performances.map((p) => p.included)).toEqual([true, false])
  })

  it('sends the same show id at every attempt', () => {
    const values = show()
    expect(toShowBody(values).id).toBe(values.id)
    expect(toShowBody(values).id).toBe(toShowBody(values).id)
  })

  it('needs a title and a performance at a venue; times need a date, an end a start', () => {
    expect(isValidShow(show())).toBe(true)
    expect(showProblems(show({ title: ' ' }))).toEqual(['title'])
    expect(showProblems(show({ performances: [] }))).toEqual(['performanceMissing'])
    // An unchecked DATAtourisme date is not saved.
    const unchecked = { ...newPerformance(), included: false, fromDatatourisme: true }
    expect(showProblems(show({ performances: [unchecked] }))).toEqual(['performanceMissing'])

    expect(performanceProblems(newPerformance())).toEqual(['venueMissing'])
    const atGraslin = show().performances[0]!
    expect(performanceProblems({ ...atGraslin, startsAt: '20:30' })).toEqual(['timeNeedsDate'])
    expect(performanceProblems({ ...atGraslin, date: '2027-02-01', endsAt: '22:00' })).toEqual([
      'endNeedsStart',
    ])
    expect(showProblems(show({ duration: '0' }))).toEqual(['duration'])
    expect(showProblems(show({ url: 'example.org' }))).toEqual(['url'])
  })

  it('checks a new venue: a name, a valid postal code, an https site', () => {
    const typed = { ...newVenue(' '), postal_code: '!!', website: 'http://example.org' }
    expect(performanceProblems({ ...newPerformance(), venue: typed })).toEqual([
      'venueName',
      'venuePostalCode',
      'venueWebsite',
    ])
    const fine = { ...newVenue('Le lieu unique'), postal_code: '44000', website: 'https://lu.fr' }
    expect(performanceProblems({ ...newPerformance(), venue: fine })).toEqual([])
  })

  it('shows the roles of the kind: playwrights for theatre, opening acts for a concert', () => {
    expect(rolesFor('theatre')).toEqual(['playwrights', 'directors', 'cast_members', 'performers'])
    expect(rolesFor('concert')).toEqual(['cast_members', 'performers', 'opening_acts'])
    expect(rolesFor('')).toHaveLength(5)
  })

  it('sends the typed fields, the names of the kind and the kept performances', () => {
    const lieu = newVenue('Le lieu unique')
    const values = show({
      kind: 'concert',
      synopsis: '  A night of jazz. ',
      duration: '90',
      company: ' ',
      names: { performers: ['Ana', ' Ana ', 'Bob'], playwrights: ['Molière'] },
      datatourismeUuid: 'dt-9',
      performances: [
        { ...newPerformance(), venue: lieu, date: '2027-04-01', startsAt: '21:00', hall: ' ' },
        { ...newPerformance(), venue: lieu, timezone: 'America/Montreal' },
        { ...newPerformance(), venue: lieu, included: false, fromDatatourisme: true },
      ],
    })
    const body = toShowBody(values, 'Europe/Paris')
    expect(body).toMatchObject({
      type: 'show',
      title: 'Le Misanthrope',
      synopsis: 'A night of jazz.',
      datatourisme_uuid: 'dt-9',
      // No playwrights for a concert; names deduplicated.
      details: { kind: 'concert', performers: ['Ana', 'Bob'], duration_minutes: 90 },
    })
    expect(body.details).not.toHaveProperty('company')
    expect(body.performances).toEqual([
      {
        id: values.performances[0]!.id,
        venue_id: lieu.id,
        starts_on: '2027-04-01',
        starts_at: '21:00:00',
        timezone: 'Europe/Paris',
      },
      { id: values.performances[1]!.id, venue_id: lieu.id, timezone: 'America/Montreal' },
    ])
    // The new venue once, created before the show; a known venue never.
    expect(newVenueBodies(values)).toEqual([{ id: lieu.id, name: 'Le lieu unique' }])
    expect(newVenueBodies(show())).toEqual([])
  })
})
