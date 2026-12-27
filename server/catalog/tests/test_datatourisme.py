"""Issue #77: the DATAtourisme provider and the show lookup. DATAtourisme is mocked with
recorded answers: never a real call."""
import re
import uuid
from datetime import date, time, timedelta
from unittest import mock

import requests
import responses
from django.test import override_settings
from django.urls import reverse
from django.utils import timezone

from catalog import services
from catalog.models import LookupCache, Venue, Work
from catalog.providers.http import purge_lookup_cache
from catalog.providers.shows import DatatourismeProvider
from vulubu.testing import VulubuTestCase, make_user

from .helpers import MockedProviders, fixture
from .test_shows import WITH_SHOWS, make_show, make_venue, performance_payload

BASE = 'https://datatourisme.test/v1'
LOOKUP = reverse('v1:work-lookup')
WORKS = reverse('v1:work-list')
FEU = 'e3c9210b-98ee-3109-ae16-4dd518b0eb98'
POMME = '6f1d2c3b-1111-3222-8333-944455556666'
TODAY = date(2027, 1, 1)

with_key = override_settings(DATATOURISME_API_KEY='test-dt-key', DATATOURISME_API_BASE_URL=BASE)
without_key = override_settings(DATATOURISME_API_KEY='', DATATOURISME_API_BASE_URL=BASE)


def dt_url(path):
    return re.compile(re.escape(BASE + path) + r'(\?.*)?$')


class DatatourismeTestCase(MockedProviders, VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.user = make_user()
        self.client.force_authenticate(self.user)
        today = mock.patch.object(timezone, 'localdate', return_value=TODAY)
        today.start()
        self.addCleanup(today.stop)

    def mock_search(self, payload='datatourisme_search.json', status=200, headers=None):
        body = fixture(payload) if isinstance(payload, str) else payload
        return self.http.add(responses.GET, dt_url('/entertainmentAndEvent'), json=body, status=status,
                             headers=headers)

    def lookup(self, q='feu', city='Argentré-du-Plessis'):
        params = {'type': 'show', 'q': q}
        if city is not None:
            params['city'] = city
        return self.client.get(LOOKUP, params, **WITH_SHOWS)

    def dt_calls(self):
        return [call for call in self.http.calls if call.request.url.startswith(BASE)]


@with_key
class SearchTests(DatatourismeTestCase):
    def test_request_carries_key_filters_and_fields(self):
        self.mock_search()
        self.assertEqual(self.lookup(q='Feu "x" OR', city='Brest').status_code, 200)
        [call] = self.dt_calls()
        request = call.request
        self.assertEqual(request.headers['X-API-Key'], 'test-dt-key')
        self.assertNotIn('test-dt-key', request.url)
        params = requests.utils.urlparse(request.url).query
        query = dict(p.split('=', 1) for p in params.split('&'))
        filters = requests.utils.unquote(query['filters'].replace('+', ' '))
        self.assertEqual(filters, 'label[text]="Feu  x  OR" AND isLocatedAt.address.addressLocality[text]="Brest" '
                                  'AND type[in]=ShowEvent,TheaterEvent,Concert')
        self.assertIn('takesPlaceAt', requests.utils.unquote(query['fields']))

    def test_mapping(self):
        self.mock_search()
        data = self.lookup().data
        self.assertEqual((data['provider'], data['providers_failed']), ('datatourisme', False))
        external = {c['external_id']: c for c in data['external']}
        self.assertEqual(set(external), {FEU, POMME, '0a0b0c0d-2222-3333-8444-555566667777'})  # no exhibition
        feu = external[FEU]
        self.assertEqual(feu['title'], 'Pièce de théâtre "Feu!" de la compagnie La Levée')
        self.assertEqual(feu['synopsis'], "FEU, c'est l'histoire d'un méga incendie.\nTout public, durée 1h.")
        self.assertEqual(feu['details'], {'kind': 'theatre', 'website': None, 'datatourisme_uuid': FEU,
                                          'datatourisme_producer': 'OT - VITRE'})
        self.assertEqual(feu['contact_name'], "Centre culturel d'Argentré-du-Plessis")
        self.assertEqual(feu['attribution'], {'source': 'DATAtourisme', 'license': 'Licence Ouverte Etalab 2.0',
                                              'producer': 'OT - VITRE'})
        [performance] = feu['performances']
        self.assertEqual((performance['starts_on'], performance['starts_at'], performance['ends_at']),
                         ('2027-05-19', '19:30:00', None))
        self.assertEqual(performance['place'], {
            'street_address': 'Boulevard Sévigné', 'postal_code': '35370', 'city': 'Argentré-du-Plessis',
            'insee': '35006', 'country': 'FR', 'latitude': 48.0600152, 'longitude': -1.1581527})
        self.assertIsNone(performance['venue_id'])
        self.assertIsNone(feu['work_id'])

    def test_several_dates_closest_first_and_event_without_time(self):
        self.mock_search()
        pomme = next(c for c in self.lookup().data['external'] if c['external_id'] == POMME)
        self.assertEqual(pomme['details']['kind'], 'concert')
        self.assertEqual(pomme['details']['website'], 'https://example.org/pomme')
        self.assertEqual(pomme['synopsis'], 'Pomme en tournée.')
        rows = [(p['starts_on'], p['starts_at'], p['ends_at']) for p in pomme['performances']]
        self.assertEqual(rows, [('2026-12-30', None, None), ('2027-01-10', '20:30:00', '22:30:00'),
                                ('2027-03-02', '20:30:00', None)])  # the repeated date is dropped
        humour = next(c for c in self.lookup().data['external'] if c['details']['kind'] == 'comedy')
        self.assertEqual(humour['performances'][0]['place']['latitude'], None)

    def test_user_language(self):
        self.user.profile.language = 'en'
        self.user.profile.save()
        self.mock_search()
        pomme = next(c for c in self.lookup().data['external'] if c['external_id'] == POMME)
        self.assertEqual((pomme['title'], pomme['synopsis']), ('Pomme in concert', 'Pomme on tour.'))

    def test_known_venue_and_known_show(self):
        quartz = make_venue('Le Quartz', 'Brest', insee='29019', latitude=48.38870, longitude=-4.48710)
        show = make_show(title='Concert de Pomme', kind='concert')
        show.show_details.__class__.objects.filter(work=show).update(datatourisme_uuid=POMME)
        self.mock_search()
        pomme = next(c for c in self.lookup().data['external'] if c['external_id'] == POMME)
        self.assertEqual(pomme['work_id'], str(show.pk))
        self.assertEqual({p['venue_id'] for p in pomme['performances']}, {str(quartz.pk)})

    def test_empty(self):
        self.mock_search('datatourisme_search_empty.json')
        data = self.lookup().data
        self.assertEqual((data['external'], data['providers_failed']), ([], False))

    def test_cached_24_hours(self):
        self.mock_search()
        self.lookup()
        self.lookup()
        self.assertEqual(len(self.dt_calls()), 1)
        LookupCache.objects.filter(provider='datatourisme').update(fetched_at=timezone.now() - timedelta(hours=25))
        self.lookup()
        self.assertEqual(len(self.dt_calls()), 2)

    def test_local_shows_of_the_town_first(self):
        brest = make_venue('Le Quartz', 'Brest', insee='29019')
        make_show(title='Feu !', venue=brest)
        make_show(title='Feu de joie', venue=make_venue('Salle', 'Rennes'))
        self.mock_search('datatourisme_search_empty.json')
        local = self.lookup(q='feu', city='BREST').data['local']
        self.assertEqual([w['title'] for w in local], ['Feu !'])
        self.assertEqual(len(self.lookup(q='feu', city='29019').data['local']), 1)

    def test_query_rules(self):
        self.assertEqual(self.lookup(city=None).data['errors']['city'][0].code, 'city_required')
        self.assertEqual(self.lookup(city='  ').status_code, 400)
        self.assertEqual(self.lookup(q='f').status_code, 400)
        response = self.client.get(LOOKUP, {'type': 'book', 'q': 'dune', 'city': 'Brest'}, **WITH_SHOWS)
        self.assertEqual(response.status_code, 400)
        self.assertEqual(self.dt_calls(), [])

    def test_ten_show_lookups_a_minute(self):
        self.mock_search('datatourisme_search_empty.json')
        for _ in range(10):
            self.assertEqual(self.lookup().status_code, 200)
        self.assertEqual(self.lookup().status_code, 429)


@with_key
class FailureTests(DatatourismeTestCase):
    def assert_local_only(self):
        brest = make_venue('Le Quartz', 'Argentré-du-Plessis')
        make_show(title='Feu', venue=brest)
        data = self.lookup().data
        self.assertTrue(data['providers_failed'])
        self.assertEqual((len(data['local']), data['external']), (1, []))

    def test_server_error_and_timeout_are_not_retried(self):
        for status in (500, 503):
            with self.subTest(status=status):
                self.http.reset()
                LookupCache.objects.all().delete()
                self.mock_search({}, status=status)
                self.assert_local_only()
                self.assertEqual(len(self.dt_calls()), 1)
                Work.objects.all().delete()
                Venue.objects.all().delete()
        self.http.reset()
        self.http.add(responses.GET, dt_url('/entertainmentAndEvent'), body=requests.Timeout())
        self.assert_local_only()

    def test_bad_key(self):
        self.mock_search({'message': 'Unauthorized'}, status=401)
        self.assertTrue(self.lookup().data['providers_failed'])

    def test_429_pauses_the_whole_server(self):
        self.mock_search({}, status=429, headers={'Retry-After': '120'})
        self.assertTrue(self.lookup().data['providers_failed'])
        self.assertTrue(self.lookup(q='autre').data['providers_failed'])
        self.assertEqual(len(self.dt_calls()), 1)  # paused: the second search did not call
        LookupCache.objects.filter(query_key='!paused').update(
            payload={'until': (timezone.now() - timedelta(seconds=1)).isoformat()})
        self.http.reset()
        self.mock_search('datatourisme_search_empty.json')
        self.assertFalse(self.lookup(q='encore').data['providers_failed'])


@without_key
class NoKeyTests(DatatourismeTestCase):
    def test_local_catalogue_only(self):
        make_show(title='Feu', venue=make_venue('Salle', 'Argentré-du-Plessis'))
        data = self.lookup().data
        self.assertEqual((len(data['local']), data['external'], data['provider']), (1, [], None))
        self.assertEqual(self.dt_calls(), [])


@with_key
class CreationTests(DatatourismeTestCase):
    """The form filled from a result is sent with its `datatourisme_uuid`; the server checks it."""

    def setUp(self):
        super().setUp()
        self.venue = Venue.objects.create(name='Centre culturel', city='Argentré-du-Plessis', insee='35006',
                                          latitude=48.06005, longitude=-1.15810)

    def post(self, dt_uuid=FEU, **extra):
        body = {'type': 'show', 'title': 'Feu !', 'details': {'kind': 'theatre', 'cast_members': ['Une actrice']},
                'performances': [performance_payload(self.venue, starts_on='2027-05-19', starts_at='19:30')],
                'datatourisme_uuid': dt_uuid, **extra}
        return self.client.post(WORKS, body, format='json', **WITH_SHOWS)

    def test_checked_record_is_kept_with_the_users_values(self):
        self.http.add(responses.GET, dt_url(f'/catalog/{FEU}'), json=fixture('datatourisme_record.json'))
        response = self.post()
        self.assertEqual(response.status_code, 201, response.data)
        work = Work.objects.get(pk=response.data['id'])
        self.assertEqual((work.title, work.source), ('Feu !', 'datatourisme'))
        details = work.show_details
        self.assertEqual((str(details.datatourisme_uuid), details.datatourisme_producer, details.cast_members),
                         (FEU, 'OT - VITRE', ['Une actrice']))
        self.assertEqual(response.data['attribution']['producer'], 'OT - VITRE')
        self.venue.refresh_from_db()
        self.assertEqual(str(self.venue.datatourisme_uuid), FEU)  # same town, about 25 m away

    def test_record_from_the_search_cache_needs_no_call(self):
        self.mock_search()
        self.lookup()
        response = self.post()
        self.assertEqual(response.status_code, 201)
        self.assertEqual(str(Work.objects.get(pk=response.data['id']).show_details.datatourisme_uuid), FEU)
        self.assertEqual(len(self.dt_calls()), 1)  # the search only

    def test_already_catalogued_returns_the_show(self):
        self.http.add(responses.GET, dt_url(f'/catalog/{FEU}'), json=fixture('datatourisme_record.json'))
        first = self.post().data['id']
        other = Venue.objects.create(name='Autre salle', city='Vitré')
        response = self.post(performances=[performance_payload(other, starts_on='2027-06-01')])
        self.assertEqual((response.status_code, response.data['id']), (200, first))
        self.assertEqual(len(response.data['performances']), 2)
        self.assertEqual(len(self.dt_calls()), 1)

    def test_unavailable_or_bogus_record_creates_without_it(self):
        for status, body in ((503, {}), (404, {}), (200, fixture('datatourisme_search.json')['objects'][3])):
            with self.subTest(status=status):
                LookupCache.objects.all().delete()
                self.http.reset()
                self.http.add(responses.GET, dt_url(f'/catalog/{FEU}'), json=body, status=status)
                response = self.post()
                self.assertEqual(response.status_code, 201, response.data)
                work = Work.objects.get(pk=response.data['id'])
                self.assertEqual((work.source, work.show_details.datatourisme_uuid), ('manual', None))
                self.assertIsNone(response.data['attribution'])
                Work.objects.all().delete()

    def test_far_venue_is_not_linked(self):
        Venue.objects.filter(pk=self.venue.pk).update(latitude=48.07, longitude=-1.15)
        self.http.add(responses.GET, dt_url(f'/catalog/{FEU}'), json=fixture('datatourisme_record.json'))
        self.assertEqual(self.post().status_code, 201)
        self.venue.refresh_from_db()
        self.assertIsNone(self.venue.datatourisme_uuid)

    def test_claim_rules(self):
        response = self.client.post(WORKS, {'type': 'film', 'title': 'Film', 'datatourisme_uuid': FEU},
                                    format='json', **WITH_SHOWS)
        self.assertEqual(response.status_code, 400)
        response = self.client.post(WORKS, {'type': 'show', 'provider': 'datatourisme', 'external_id': FEU},
                                    format='json', **WITH_SHOWS)
        self.assertEqual(response.data['errors']['type'][0].code, 'show_needs_form')
        self.assertEqual(self.post(details={'kind': 'theatre', 'datatourisme_uuid': FEU}).status_code, 400)


class ProviderUnitTests(VulubuTestCase):
    def test_times_and_dates(self):
        record = {'uuid': str(uuid.uuid4()), 'label': {'@fr': 'X'}, 'type': ['TheaterEvent'],
                  'takesPlaceAt': [{'startDate': 'nope', 'startTime': '20:00'}, {'startDate': '2027-02-01',
                                                                                  'startTime': '25:00'}]}
        candidate = DatatourismeProvider().candidate(record, 'fr')
        self.assertEqual([(p['starts_on'], p['starts_at']) for p in candidate.performances],
                         [(date(2027, 2, 1), None), (None, None)])
        self.assertIsNone(DatatourismeProvider().candidate({**record, 'label': {}}, 'fr'))

    def test_purge(self):
        old = timezone.now() - timedelta(hours=25)
        LookupCache.objects.create(work_type='show', provider='datatourisme', query_key='a', payload={},
                                   fetched_at=old)
        LookupCache.objects.create(work_type='film', provider='tmdb', query_key='b', payload={}, fetched_at=old)
        self.assertEqual(purge_lookup_cache(), 1)
        self.assertEqual(list(LookupCache.objects.values_list('provider', flat=True)), ['tmdb'])

    def test_website_is_the_first_https_homepage(self):
        website = DatatourismeProvider.website
        self.assertEqual(website({'hasContact': [{'homepage': ['http://a.fr']}, {'homepage': ['https://b.fr/x']}]}),
                         'https://b.fr/x')
        self.assertIsNone(website({'hasContact': [{'homepage': ['http://a.fr']}]}))
        self.assertIsNone(website({}))

    def test_time_parsing(self):
        from catalog.providers.shows import _time

        self.assertEqual((_time('19:30'), _time('19:30:00'), _time(None)), (time(19, 30), time(19, 30), None))
