"""Issue #75: shows, venues and performances (decision 33). No provider is called:
the show chain is empty until DATAtourisme (#77)."""
import uuid
from datetime import date, time

from django.db import IntegrityError, connection, transaction
from django.urls import reverse

from catalog.models import Artwork, Performance, ShowDetails, Venue, Work
from entries.models import Entry
from social.tests import make_entry
from vulubu.client import TYPES_HEADER
from vulubu.testing import VulubuTestCase, make_user

WORKS = reverse('v1:work-list')
VENUES = reverse('v1:venue-list')
WITH_SHOWS = {f'HTTP_{TYPES_HEADER.upper().replace("-", "_")}': 'book,film,series,video,show'}
WITHOUT_SHOWS = {f'HTTP_{TYPES_HEADER.upper().replace("-", "_")}': 'book,film,series,video'}


def make_venue(name='Le Quartz', city='Brest', **extra):
    return Venue.objects.create(name=name, city=city, **extra)


def make_show(title='Feu !', venue=None, kind='theatre', user=None, starts_on=date(2027, 3, 12), **details):
    work = Work.objects.create(type='show', title=title, source='manual', created_by=user)
    ShowDetails.objects.create(work=work, kind=kind, **details)
    Performance.objects.create(id=uuid.uuid4(), work=work, venue=venue or make_venue(), starts_on=starts_on,
                               created_by=user)
    return work


def performance_payload(venue, **extra):
    return {'id': str(uuid.uuid4()), 'venue_id': str(venue.pk), **extra}


class ShowConstraintTests(VulubuTestCase):
    """The constraints of docs/data-model.md § 5.2, § 5.5, § 5.6 and § 6.1, in the database."""

    def setUp(self):
        super().setUp()
        self.venue = make_venue()
        self.show = make_show(venue=self.venue)

    def add(self, **values):
        values = {'id': uuid.uuid4(), 'work': self.show, 'venue': self.venue, **values}
        with transaction.atomic():
            return Performance.objects.create(**values)

    def test_a_performance_needs_a_venue(self):
        with self.assertRaises(IntegrityError), connection.cursor() as cursor, transaction.atomic():
            cursor.execute("INSERT INTO catalog_show_performance (id, work_id) VALUES (%s, %s)",
                           [uuid.uuid4(), self.show.pk])

    def test_two_undated_performances_in_one_venue_are_one(self):
        self.add(starts_on=None)
        with self.assertRaises(IntegrityError):
            self.add(starts_on=None)

    def test_same_date_twice_needs_another_time(self):
        self.add(starts_on=date(2027, 4, 1), starts_at=time(15))
        self.add(starts_on=date(2027, 4, 1), starts_at=time(20, 30))
        with self.assertRaises(IntegrityError):
            self.add(starts_on=date(2027, 4, 1), starts_at=time(20, 30))

    def test_a_time_needs_a_date_and_an_end_a_start(self):
        with self.assertRaises(IntegrityError):
            self.add(starts_on=None, starts_at=time(20))
        with self.assertRaises(IntegrityError):
            self.add(starts_on=date(2027, 5, 1), ends_at=time(22))

    def test_kind_rules(self):
        with self.assertRaises(IntegrityError), transaction.atomic():
            make_show(title='Concert', kind='concert', directors=['Quelqu’un'])
        with self.assertRaises(IntegrityError), transaction.atomic():
            make_show(title='Pièce', kind='theatre', opening_acts=['Quelqu’un'])
        make_show(title='Opéra', kind='opera', directors=['Quelqu’un'])
        make_show(title='Sans genre', kind=None, directors=['A'], opening_acts=['B'])

    def test_a_film_has_no_performance(self):
        film = Work.objects.create(type='film', title='Un film', source='manual')
        with self.assertRaises(IntegrityError), connection.cursor() as cursor, transaction.atomic():
            cursor.execute("INSERT INTO catalog_show_performance (id, work_id, work_type, venue_id) "
                           "VALUES (%s, %s, 'film', %s)", [uuid.uuid4(), film.pk, self.venue.pk])

    def test_a_venue_with_performances_cannot_be_deleted(self):
        with self.assertRaises(IntegrityError), transaction.atomic():
            self.venue.delete()

    def test_show_website_format(self):
        for website in ('http://x.fr', 'https://' + 'x' * 500):
            with self.subTest(website=website[:12]), self.assertRaises(IntegrityError), transaction.atomic():
                make_show(title='Site', website=website)
        make_show(title='Site', website='https://x.fr')

    def test_venue_formats(self):
        for values in ({'postal_code': '2'}, {'insee': '2C001'}, {'country': 'fr'}, {'website': 'http://x.fr'},
                       {'latitude': 48.39}, {'name': ''}):
            with self.subTest(values=values), self.assertRaises(IntegrityError), transaction.atomic():
                make_venue(**{'name': 'Salle', **values})
        make_venue(name='Salle', postal_code='29200', insee='29019', country='FR', latitude=48.39, longitude=-4.49,
                   website='https://www.lequartz.com')

    def test_an_entry_only_cites_a_performance_of_its_show(self):
        user = make_user()
        other = make_show(title='Autre')
        with self.assertRaises(IntegrityError), transaction.atomic():
            make_entry(user, self.show, performance=other.performances.get())
        film = Work.objects.create(type='film', title='Un film', source='manual')
        with self.assertRaises(IntegrityError), transaction.atomic():
            make_entry(user, film, performance=self.show.performances.get())

    def test_deleting_a_performance_keeps_the_entry(self):
        performance = self.show.performances.get()
        self.add(starts_on=date(2027, 6, 1))
        entry = make_entry(make_user(), self.show, performance=performance, rating_objective=5)
        performance.delete()
        entry.refresh_from_db()
        self.assertIsNone(entry.performance_id)
        self.assertEqual((entry.work_id, entry.rating_objective), (self.show.pk, 5))


class ShowCreationTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.user = make_user()
        self.client.force_authenticate(self.user)
        self.venue = make_venue()

    def post(self, **data):
        body = {'type': 'show', 'title': 'Feu !', 'details': {'kind': 'theatre'},
                'performances': [performance_payload(self.venue, starts_on='2027-03-12', starts_at='20:30')], **data}
        return self.client.post(WORKS, body, format='json', **WITH_SHOWS)

    def test_create_with_performances(self):
        response = self.post(id=str(uuid.uuid4()),
                             details={'kind': 'theatre', 'playwrights': ['Lorraine de Sagazan'], 'company': 'Cie'})
        self.assertEqual(response.status_code, 201, response.data)
        work = Work.objects.get(pk=response.data['id'])
        self.assertEqual((work.type, work.source, work.created_by), ('show', 'manual', self.user))
        self.assertEqual(response.data['people'], ['Lorraine de Sagazan'])
        [performance] = response.data['performances']
        self.assertEqual(performance['venue']['name'], 'Le Quartz')
        self.assertEqual((performance['starts_on'], performance['starts_at'], performance['timezone']),
                         ('2027-03-12', '20:30:00', 'Europe/Paris'))
        self.assertEqual(Performance.objects.get().created_by, self.user)
        # A show's poster is uploaded (OEU-19): no pending artwork, no job.
        self.assertFalse(Artwork.objects.filter(work=work).exists())
        self.assertEqual(self.jobs, [])

    def test_a_show_needs_a_performance_with_a_venue(self):
        response = self.post(performances=[])
        self.assertEqual(response.status_code, 400)
        self.assertEqual(response.data['errors']['performances'][0].code, 'performance_required')
        response = self.post(performances=[{'id': str(uuid.uuid4()), 'starts_on': '2027-03-12'}])
        self.assertEqual(response.status_code, 400)
        self.assertIn('venue_id', response.data['errors']['performances'][0])
        response = self.post(performances=[performance_payload(Venue(pk=uuid.uuid4()))])
        self.assertEqual(response.data['errors']['performances'][0]['venue_id'][0].code, 'unknown_venue')
        self.assertFalse(Work.objects.exists())

    def test_performance_rules(self):
        cases = [({'starts_at': '20:00'}, 'starts_at'), ({'starts_on': '2027-03-12', 'ends_at': '22:00'}, 'ends_at'),
                 ({'timezone': 'Mars/Olympus'}, 'timezone'), ({'canceled': True}, 'canceled')]
        for extra, field in cases:
            with self.subTest(extra=extra):
                response = self.post(performances=[performance_payload(self.venue, **extra)])
                self.assertEqual(response.status_code, 400)
                self.assertIn(field, response.data['errors']['performances'][0])

    def test_only_a_show_has_performances(self):
        response = self.client.post(WORKS, {'type': 'film', 'title': 'Un film',
                                            'performances': [performance_payload(self.venue)]},
                                    format='json', **WITH_SHOWS)
        self.assertEqual(response.status_code, 400)
        self.assertEqual(response.data['errors']['performances'][0].code, 'not_a_show')

    def test_website(self):
        response = self.post(details={'kind': 'theatre', 'website': 'https://www.lequartz.com/feu'})
        self.assertEqual(response.status_code, 201, response.data)
        self.assertEqual(response.data['details']['website'], 'https://www.lequartz.com/feu')
        for website in ('http://www.lequartz.com', 'https://' + 'x' * 500):
            with self.subTest(website=website[:20]):
                response = self.post(details={'kind': 'theatre', 'website': website})
                self.assertEqual(response.status_code, 400)
                self.assertIn('website', response.data['errors']['details'])

    def test_kind_rules(self):
        response = self.post(details={'kind': 'concert', 'directors': ['A'], 'opening_acts': ['B']})
        self.assertEqual(response.status_code, 400)
        self.assertIn('directors', response.data['errors']['details'])
        response = self.post(details={'kind': 'theatre', 'opening_acts': ['B']})
        self.assertIn('opening_acts', response.data['errors']['details'])
        response = self.post(details={'kind': 'ballet'})
        self.assertEqual(response.status_code, 400)

    def test_datatourisme_fields_are_read_only(self):
        response = self.post(details={'kind': 'theatre', 'datatourisme_uuid': str(uuid.uuid4())})
        self.assertEqual(response.status_code, 400)
        self.assertIn('datatourisme_uuid', response.data['errors']['details'])
        response = self.client.post(VENUES, {'name': 'Salle', 'datatourisme_uuid': str(uuid.uuid4())}, format='json')
        self.assertEqual(response.status_code, 400)

    def test_replay_adds_missing_performances_only(self):
        work_id, first = str(uuid.uuid4()), performance_payload(self.venue, starts_on='2027-03-12')
        self.assertEqual(self.post(id=work_id, performances=[first]).status_code, 201)
        second = performance_payload(self.venue, starts_on='2027-03-13')
        same_as_first = performance_payload(self.venue, starts_on='2027-03-12')
        response = self.post(id=work_id, performances=[first, second, same_as_first])
        self.assertEqual(response.status_code, 200, response.data)
        self.assertEqual([p['starts_on'] for p in response.data['performances']], ['2027-03-12', '2027-03-13'])

    def test_a_performance_id_of_another_show_is_refused(self):
        other = make_show(title='Autre', venue=self.venue)
        taken = str(other.performances.get().pk)
        response = self.post(performances=[{'id': taken, 'venue_id': str(self.venue.pk)}])
        self.assertEqual(response.status_code, 400)
        self.assertEqual(Work.objects.filter(type='show').count(), 1)


class TypeNegotiationTests(VulubuTestCase):
    """An app that does not know shows never sees one (X-Vulubu-Types)."""

    def setUp(self):
        super().setUp()
        self.user = make_user()
        self.client.force_authenticate(self.user)
        self.show = make_show()
        self.entry = make_entry(self.user, self.show, performance=self.show.performances.get())

    def test_old_apps_do_not_see_shows(self):
        detail = reverse('v1:work-detail', args=[self.show.pk])
        self.assertEqual(self.client.get(detail, **WITHOUT_SHOWS).status_code, 404)
        self.assertEqual(self.client.get(detail).status_code, 404)  # no header: book, film, series
        self.assertEqual(self.client.get(reverse('v1:entry-detail', args=[self.entry.pk]),
                                         **WITHOUT_SHOWS).status_code, 404)
        ids = [e['id'] for e in self.client.get(reverse('v1:entry-list'), **WITHOUT_SHOWS).data['results']]
        self.assertNotIn(str(self.entry.pk), ids)

    def test_new_apps_get_the_show_with_its_performance(self):
        response = self.client.get(reverse('v1:entry-detail', args=[self.entry.pk]), **WITH_SHOWS)
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.data['performance_id'], str(self.entry.performance_id))
        self.assertEqual(len(response.data['work']['performances']), 1)


class PerformanceRouteTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.creator, self.other = make_user(), make_user('autre@example.org')
        self.staff = make_user('staff@example.org', is_staff=True)
        self.venue = make_venue()
        self.show = make_show(venue=self.venue, user=self.creator)
        self.first = self.show.performances.get()
        self.url = reverse('v1:work-performances', args=[self.show.pk])

    def detail(self, performance):
        return reverse('v1:performance-detail', args=[self.show.pk, performance.pk])

    def add(self, user, **extra):
        self.client.force_authenticate(user)
        return self.client.post(self.url, performance_payload(self.venue, **extra), format='json', **WITH_SHOWS)

    def test_add_is_idempotent(self):
        payload = performance_payload(self.venue, starts_on='2027-04-02', hall='Grande salle')
        self.client.force_authenticate(self.other)
        response = self.client.post(self.url, payload, format='json', **WITH_SHOWS)
        self.assertEqual(response.status_code, 201, response.data)
        self.assertEqual(response.data['hall'], 'Grande salle')
        again = self.client.post(self.url, payload, format='json', **WITH_SHOWS)
        self.assertEqual((again.status_code, again.data['id']), (200, payload['id']))
        self.assertNotIn('code', again.data)

    def test_same_venue_and_date_is_the_existing_one(self):
        response = self.add(self.other, starts_on='2027-03-12')
        self.assertEqual(response.status_code, 200)
        self.assertEqual((response.data['id'], response.data['code']), (str(self.first.pk), 'already_exists'))

    def test_not_a_show_and_unknown_type(self):
        film = Work.objects.create(type='film', title='Un film', source='manual')
        self.client.force_authenticate(self.other)
        response = self.client.post(reverse('v1:work-performances', args=[film.pk]),
                                    performance_payload(self.venue), format='json', **WITH_SHOWS)
        self.assertEqual(response.data['code'], 'not_a_show')
        response = self.client.post(self.url, performance_payload(self.venue), format='json', **WITHOUT_SHOWS)
        self.assertEqual(response.status_code, 404)

    def test_only_the_creator_or_staff_change_a_performance(self):
        self.client.force_authenticate(self.other)
        self.assertEqual(self.client.patch(self.detail(self.first), {'canceled': True}, format='json',
                                           **WITH_SHOWS).status_code, 403)
        self.client.force_authenticate(self.creator)
        response = self.client.patch(self.detail(self.first), {'canceled': True, 'starts_at': '20:00'},
                                     format='json', **WITH_SHOWS)
        self.assertEqual(response.status_code, 200, response.data)
        self.assertEqual((response.data['canceled'], response.data['starts_at']), (True, '20:00:00'))
        self.client.force_authenticate(self.staff)
        response = self.client.patch(self.detail(self.first), {'hall': 'Petite salle'}, format='json', **WITH_SHOWS)
        self.assertEqual(response.data['hall'], 'Petite salle')
        self.assertTrue(response.data['canceled'])

    def test_patch_keeps_the_rules(self):
        self.client.force_authenticate(self.creator)
        response = self.client.patch(self.detail(self.first), {'starts_on': None, 'starts_at': '20:00'},
                                     format='json', **WITH_SHOWS)
        self.assertEqual(response.status_code, 400)
        self.assertEqual(response.data['errors']['starts_at'][0].code, 'time_needs_date')
        second = Performance.objects.create(id=uuid.uuid4(), work=self.show, venue=self.venue,
                                            starts_on=date(2027, 3, 13), created_by=self.creator)
        response = self.client.patch(self.detail(second), {'starts_on': '2027-03-12'}, format='json', **WITH_SHOWS)
        self.assertEqual(response.data['code'], 'already_exists')

    def test_delete_mine_but_never_the_last(self):
        self.client.force_authenticate(self.creator)
        response = self.client.delete(self.detail(self.first), **WITH_SHOWS)
        self.assertEqual(response.data['code'], 'last_performance')
        other_one = Performance.objects.create(id=uuid.uuid4(), work=self.show, venue=self.venue,
                                               starts_on=date(2027, 3, 13), created_by=self.other)
        self.assertEqual(self.client.delete(self.detail(other_one), **WITH_SHOWS).status_code, 403)
        self.assertEqual(self.client.delete(self.detail(self.first), **WITH_SHOWS).status_code, 204)
        self.client.force_authenticate(self.staff)
        self.assertEqual(self.client.delete(self.detail(other_one), **WITH_SHOWS).status_code, 400)

    def test_a_performance_of_another_show_is_not_found(self):
        other = make_show(title='Autre', user=self.creator)
        self.client.force_authenticate(self.creator)
        url = reverse('v1:performance-detail', args=[self.show.pk, other.performances.get().pk])
        self.assertEqual(self.client.delete(url, **WITH_SHOWS).status_code, 404)


class VenueTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.user = make_user()
        self.client.force_authenticate(self.user)

    def test_create_is_idempotent_on_the_id(self):
        venue_id = str(uuid.uuid4())
        body = {'id': venue_id, 'name': ' Le Mac Orlan ', 'city': 'Brest', 'postal_code': '29200 ', 'country': 'FR'}
        response = self.client.post(VENUES, body, format='json')
        self.assertEqual(response.status_code, 201, response.data)
        venue = Venue.objects.get(pk=venue_id)
        self.assertEqual((venue.name_normalized, venue.postal_code, venue.created_by), ('le mac orlan', '29200',
                                                                                        self.user))
        self.assertEqual(self.client.post(VENUES, body, format='json').status_code, 200)
        self.assertEqual(Venue.objects.count(), 1)

    def test_create_rules(self):
        for body in ({'city': 'Brest'}, {'name': 'x', 'latitude': 48.3}, {'name': 'x', 'website': 'http://x.fr'},
                     {'name': 'x', 'insee': '2C001'}, {'name': 'x', 'unknown': 1}):
            with self.subTest(body=body):
                self.assertEqual(self.client.post(VENUES, body, format='json').status_code, 400)

    def test_search(self):
        make_venue('Le Quartz', 'Brest')
        make_venue('Quartz Café', 'Quimper')
        make_venue('Le Mac Orlan', 'Brest', insee='29019')
        names = [v['name'] for v in self.client.get(VENUES, {'q': 'quartz'}).data]
        self.assertEqual(sorted(names), ['Le Quartz', 'Quartz Café'])
        names = [v['name'] for v in self.client.get(VENUES, {'q': 'quartz', 'city': 'brest'}).data]
        self.assertEqual(names, ['Le Quartz'])
        names = [v['name'] for v in self.client.get(VENUES, {'q': 'orlan', 'city': '29019'}).data]
        self.assertEqual(names, ['Le Mac Orlan'])
        self.assertEqual(self.client.get(VENUES, {'q': 'q'}).status_code, 400)


class ShowCreditsTests(VulubuTestCase):
    """OEU-18: PATCH works/{id}/ fills the empty credits of a show in my list."""

    def setUp(self):
        super().setUp()
        self.user = make_user()
        self.client.force_authenticate(self.user)
        self.show = make_show(kind='theatre', playwrights=['Lorraine de Sagazan'])
        self.url = reverse('v1:work-detail', args=[self.show.pk])

    def patch(self, details):
        return self.client.patch(self.url, {'details': details}, format='json', **WITH_SHOWS)

    def test_needs_the_show_in_my_list(self):
        self.assertEqual(self.patch({'cast_members': ['A']}).status_code, 403)
        make_entry(self.user, self.show)
        response = self.patch({'cast_members': [' A ', 'B', 'A'], 'company': 'Cie'})
        self.assertEqual(response.status_code, 200, response.data)
        self.assertEqual(response.data['details']['cast_members'], ['A', 'B'])
        self.assertEqual(response.data['details']['company'], 'Cie')

    def test_website_is_filled_like_a_credit(self):
        make_entry(self.user, self.show)
        self.assertEqual(self.patch({'website': 'http://x.fr'}).status_code, 400)
        response = self.patch({'website': ' https://x.fr/feu '})
        self.assertEqual(response.data['details']['website'], 'https://x.fr/feu')
        self.assertEqual(self.patch({'website': 'https://autre.fr'}).data['code'], 'already_set')

    def test_a_user_fills_but_does_not_replace(self):
        make_entry(self.user, self.show)
        response = self.patch({'playwrights': ['Quelqu’un d’autre']})
        self.assertEqual(response.data['code'], 'already_set')
        self.assertEqual(self.patch({'playwrights': ['Lorraine de Sagazan']}).status_code, 200)

    def test_staff_replaces(self):
        self.client.force_authenticate(make_user('staff@example.org', is_staff=True))
        response = self.patch({'playwrights': ['Autre'], 'company': ''})
        self.assertEqual(response.status_code, 200, response.data)
        self.assertEqual(response.data['details']['playwrights'], ['Autre'])

    def test_kind_rules(self):
        make_entry(self.user, self.show)
        response = self.patch({'opening_acts': ['B']})
        self.assertEqual(response.status_code, 400)
        self.assertIn('opening_acts', response.data['errors'])


class EntryPerformanceTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.user = make_user()
        self.client.force_authenticate(self.user)
        self.show = make_show()
        self.performance = self.show.performances.get()

    def put(self, work, **extra):
        entry_id = uuid.uuid4()
        body = {'work_id': str(work.pk), 'status': 'finished', **extra}
        return entry_id, self.client.put(reverse('v1:entry-detail', args=[entry_id]), body, format='json',
                                         **WITH_SHOWS)

    def test_an_entry_cites_a_performance_of_its_show(self):
        entry_id, response = self.put(self.show, performance_id=str(self.performance.pk))
        self.assertIn(response.status_code, (200, 201), response.data)
        self.assertEqual(response.data['performance_id'], str(self.performance.pk))
        self.assertEqual(Entry.objects.get(pk=entry_id).performance, self.performance)

    def test_refused_for_another_show_or_type(self):
        other = make_show(title='Autre')
        _, response = self.put(self.show, performance_id=str(other.performances.get().pk))
        self.assertEqual(response.status_code, 400)
        self.assertIn('performance_id', response.data['errors'])
        film = Work.objects.create(type='film', title='Un film', source='manual')
        _, response = self.put(film, performance_id=str(self.performance.pk))
        self.assertEqual(response.status_code, 400)
        self.assertIn('performance_id', response.data['errors'])

    def test_export_names_the_performance(self):
        from accounts.services import export_data

        make_entry(self.user, self.show, performance=self.performance)
        [row] = export_data(self.user)['entries']
        self.assertEqual(row['performance'], {'id': str(self.performance.pk), 'venue': 'Le Quartz',
                                              'starts_on': '2027-03-12'})
