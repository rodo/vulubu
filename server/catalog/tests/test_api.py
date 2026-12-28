"""works/lookup, works/ and works/{id}/ for the three types."""
import uuid

from django.urls import reverse

from catalog.models import Artwork, BookDetails, FilmDetails, SeriesDetails, Work
from vulubu.testing import VulubuTestCase, make_user

from .helpers import MockedProviders, with_keys, without_keys

LOOKUP = reverse('v1:work-lookup')
WORKS = reverse('v1:work-list')


def detail_url(work_id):
    return reverse('v1:work-detail', args=[work_id])


class CatalogApiTestCase(MockedProviders, VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.user = make_user()
        self.client.force_authenticate(self.user)

    def create(self, data, expected=201):
        with self.captureOnCommitCallbacks(execute=True):
            response = self.client.post(WORKS, data, format='json')
        self.assertEqual(response.status_code, expected, response.content)
        return response.json()


class PermissionTests(CatalogApiTestCase):
    def test_anonymous_is_refused_everywhere(self):
        self.client.force_authenticate(None)
        work = Work.objects.create(type='book', title='Dune', source='manual')
        for method, path in [('get', f'{LOOKUP}?type=book&q=dune'), ('post', WORKS), ('get', detail_url(work.pk))]:
            with self.subTest(path=path):
                response = getattr(self.client, method)(path)
                self.assertEqual(response.status_code, 401)
                self.assertEqual(response.json()['code'], 'not_authenticated')

    def test_the_catalogue_is_shared_between_users(self):
        """Works are public to every logged-in user, whoever created them (§ 3.2)."""
        work = self.create({'type': 'film', 'title': 'Primer', 'year': 2004})
        other = make_user('other@example.org')
        self.client.force_authenticate(other)
        self.assertEqual(self.client.get(detail_url(work['id'])).status_code, 200)
        self.assertEqual(self.client.get(f'{LOOKUP}?type=film&q=primer').json()['local'][0]['id'], work['id'])


@without_keys
class LookupTests(CatalogApiTestCase):
    def test_local_works_come_first_and_external_ones_are_marked_when_known(self):
        self.mock_json('openlibrary', '/search.json', 'openlibrary_search_dune.json')
        known = Work.objects.create(type='book', title='Dune', source='openlibrary', year=1965)
        BookDetails.objects.create(work=known, openlibrary_id='OL893415W', authors=['Frank Herbert'])
        Work.objects.create(type='film', title='Dune', source='manual')  # another type: not listed

        data = self.client.get(LOOKUP, {'type': 'book', 'q': 'dune'}).json()
        self.assertEqual([w['id'] for w in data['local']], [str(known.pk)])
        self.assertEqual(data['provider'], 'openlibrary')
        self.assertEqual(data['external'][0]['work_id'], str(known.pk))
        self.assertIsNone(data['external'][1]['work_id'])
        self.assertFalse(data['providers_failed'])

    def test_fuzzy_search_in_the_local_catalogue(self):
        self.mock_json('openlibrary', '/search.json', 'openlibrary_search_empty.json')
        Work.objects.create(type='book', title="L'Écume des jours", source='manual')
        data = self.client.get(LOOKUP, {'type': 'book', 'q': 'ecume des jour'}).json()
        self.assertEqual([w['title'] for w in data['local']], ["L'Écume des jours"])

    def test_isbn_lookup_accepts_isbn10(self):
        self.mock_json('openlibrary', '/search.json', 'openlibrary_search_isbn.json')
        data = self.client.get(LOOKUP, {'type': 'book', 'isbn': '2-07-061275-9'}).json()
        self.assertEqual(data['external'][0]['details']['isbn13'], '9782070612758')
        self.assertIn('isbn%3A9782070612758', self.http.calls[0].request.url)

    def test_invalid_queries(self):
        for params in [{'type': 'book', 'isbn': '9782070612757'}, {'type': 'film', 'isbn': '9782070612758'},
                       {'type': 'book'}, {'type': 'comic', 'q': 'x'}, {'type': 'book', 'q': 'x'}]:
            with self.subTest(**params):
                response = self.client.get(LOOKUP, params)
                self.assertEqual(response.status_code, 400)
                self.assertEqual(response.json()['code'], 'invalid')
        self.assertEqual(len(self.http.calls), 0)

    def test_fallback_when_the_main_provider_fails(self):
        self.mock_status('openlibrary', '/search.json', 503)
        self.mock_json('tvmaze', '/search/shows', 'tvmaze_search.json')
        data = self.client.get(LOOKUP, {'type': 'book', 'q': 'dune'}).json()
        self.assertEqual(data['external'], [])
        self.assertTrue(data['providers_failed'])
        with with_keys:
            self.mock_json('googlebooks', '/volumes', 'googlebooks_search.json')
            self.mock_xml('bnf', '/SRU', 'bnf_not_found.xml')
            data = self.client.get(LOOKUP, {'type': 'book', 'q': 'dune2'}).json()
        self.assertEqual(data['provider'], 'googlebooks')
        self.assertFalse(data['providers_failed'])

    def test_series_without_tmdb_key_use_tvmaze(self):
        self.mock_json('tvmaze', '/search/shows', 'tvmaze_search.json')
        data = self.client.get(LOOKUP, {'type': 'series', 'q': 'game of thrones'}).json()
        self.assertEqual(data['provider'], 'tvmaze')
        self.assertEqual(data['external'][0]['year'], 2011)

    def test_lookup_is_throttled_per_user(self):
        self.set_throttle_rates({'auth': '10/min', 'lookup': '2/min'})
        self.mock_json('openlibrary', '/search.json', 'openlibrary_search_empty.json')
        codes = [self.client.get(LOOKUP, {'type': 'book', 'q': f'dune {i}'}).status_code for i in range(3)]
        self.assertEqual(codes, [200, 200, 429])
        self.client.force_authenticate(make_user('other@example.org'))
        self.assertEqual(self.client.get(LOOKUP, {'type': 'book', 'q': 'dune'}).status_code, 200)


@with_keys
class FilmLookupTests(CatalogApiTestCase):
    def test_results_show_year_and_director(self):
        """OEU-6: remakes are told apart by year and director."""
        self.mock_json('tmdb', '/search/movie', 'tmdb_search_movie.json')
        self.mock_json('tmdb', '/movie/438631', 'tmdb_movie_438631.json')
        self.mock_json('tmdb', '/movie/841', 'tmdb_movie_841.json')
        data = self.client.get(LOOKUP, {'type': 'film', 'q': 'Dune'}).json()
        self.assertEqual([(c['year'], c['people']) for c in data['external']],
                         [(2021, ['Denis Villeneuve']), (1984, ['David Lynch'])])


class CreateExternalTests(CatalogApiTestCase):
    @without_keys
    def test_create_a_book_from_an_isbn_result(self):
        self.mock_json('openlibrary', '/search.json', 'openlibrary_search_isbn.json')
        data = self.create({'type': 'book', 'provider': 'openlibrary', 'external_id': 'isbn:9782070612758'})
        self.assertEqual((data['type'], data['title'], data['source']), ('book', 'Le Petit Prince', 'openlibrary'))
        self.assertEqual(data['details']['isbn13'], '9782070612758')
        self.assertEqual(data['people'], ['Antoine de Saint-Exupéry'])
        self.assertEqual(data['artwork']['status'], 'pending')
        work = Work.objects.get(pk=data['id'])
        self.assertEqual(work.created_by, self.user)
        self.assertEqual(work.artwork.provider, 'openlibrary')
        self.assertEqual([job['args'] for job in self.jobs_of('fetch_artwork')], [{'work_id': data['id']}])
        self.assertEqual(self.jobs_of('fetch_artwork')[0]['queue_name'], 'artwork')

    @with_keys
    def test_create_a_film_twice_returns_the_same_work(self):
        """OEU-5: the same TMDB film is never duplicated."""
        self.mock_json('tmdb', '/movie/438631', 'tmdb_movie_438631.json')
        first = self.create({'type': 'film', 'provider': 'tmdb', 'external_id': '438631'})
        self.assertEqual(first['details']['directors'], ['Denis Villeneuve'])
        self.assertEqual(first['details']['runtime_minutes'], 156)
        other = make_user('other@example.org')
        self.client.force_authenticate(other)
        second = self.create({'type': 'film', 'provider': 'tmdb', 'external_id': '438631'}, expected=200)
        self.assertEqual(first['id'], second['id'])
        self.assertEqual(Work.objects.count(), 1)
        self.assertEqual(len(self.jobs_of('fetch_artwork')), 1)

    @with_keys
    def test_the_app_sends_a_null_isbn_for_a_film(self):
        """The app encodes absent optional fields as null (bug of 0.2.0 and 0.3.0)."""
        self.mock_json('tmdb', '/movie/438631', 'tmdb_movie_438631.json')
        data = self.create({'type': 'film', 'provider': 'tmdb', 'external_id': '438631', 'isbn': None})
        self.assertEqual(data['title'], 'Dune')

    @with_keys
    def test_create_a_series_from_tmdb(self):
        self.mock_json('tmdb', '/tv/1399', 'tmdb_tv_1399.json')
        data = self.create({'type': 'series', 'provider': 'tmdb', 'external_id': '1399'})
        self.assertEqual(data['details']['season_count'], 8)
        self.assertEqual(data['details']['source_status'], 'ended')
        self.assertEqual(data['people'], ['David Benioff', 'D. B. Weiss'])

    @with_keys
    def test_the_same_series_from_the_fallback_is_found_by_imdb_id(self):
        self.mock_json('tmdb', '/tv/1399', 'tmdb_tv_1399.json')
        self.mock_json('tvmaze', '/shows/82', 'tvmaze_show_82.json')
        first = self.create({'type': 'series', 'provider': 'tmdb', 'external_id': '1399'})
        second = self.create({'type': 'series', 'provider': 'tvmaze', 'external_id': '82'}, expected=200)
        self.assertEqual(first['id'], second['id'])

    @without_keys
    def test_provider_without_key_or_unknown_id(self):
        self.mock_json('openlibrary', '/search.json', 'openlibrary_search_empty.json')
        response = self.client.post(WORKS, {'type': 'film', 'provider': 'tmdb', 'external_id': '1'}, format='json')
        self.assertEqual(response.status_code, 400)
        response = self.client.post(WORKS, {'type': 'book', 'provider': 'openlibrary', 'external_id': 'OL1W'},
                                    format='json')
        self.assertEqual(response.status_code, 400)
        self.assertIn('external_id', response.json()['errors'])

    @without_keys
    def test_provider_down_is_a_503(self):
        self.mock_status('openlibrary', '/search.json', 502)
        response = self.client.post(WORKS, {'type': 'book', 'provider': 'openlibrary', 'external_id': 'OL1W'},
                                    format='json')
        self.assertEqual(response.status_code, 503)
        self.assertEqual(response.json()['code'], 'provider_unavailable')


class CreateManualTests(CatalogApiTestCase):
    def test_create_one_work_of_each_type(self):
        book = self.create({'type': 'book', 'title': 'Mon carnet', 'year': 2020,
                            'details': {'authors': ['Moi'], 'page_count': 120, 'isbn13': '2-07-061275-9'}})
        film = self.create({'type': 'film', 'title': 'Film de vacances',
                            'details': {'directors': ['Moi'], 'runtime_minutes': 12}})
        series = self.create({'type': 'series', 'title': 'Websérie', 'details': {
            'creators': ['Moi'], 'season_count': 2, 'first_year': 2019, 'last_year': 2021, 'source_status': 'ended'}})
        self.assertEqual(book['details']['isbn13'], '9782070612758')  # ISBN-10 converted
        self.assertEqual(book['details']['isbn10'], '2070612759')
        self.assertEqual(film['details']['runtime_minutes'], 12)
        self.assertEqual(series['details']['season_count'], 2)
        self.assertEqual({w['source'] for w in (book, film, series)}, {'manual'})
        self.assertEqual(BookDetails.objects.count() + FilmDetails.objects.count() + SeriesDetails.objects.count(), 3)
        self.assertEqual(Artwork.objects.filter(status='pending').count(), 3)

    def test_a_field_of_another_type_is_refused(self):
        cases = [
            ('book', {'runtime_minutes': 90}),
            ('film', {'isbn13': '9782070612758'}),
            ('film', {'season_count': 3}),
            ('series', {'authors': ['X']}),
        ]
        for work_type, details in cases:
            with self.subTest(work_type=work_type, details=details):
                response = self.client.post(WORKS, {'type': work_type, 'title': 'X', 'details': details},
                                            format='json')
                self.assertEqual(response.status_code, 400)
                self.assertIn('details', response.json()['errors'])
        self.assertFalse(Work.objects.exists())

    def test_invalid_values_are_refused(self):
        cases = [
            {'type': 'book', 'title': '   '},
            {'type': 'book', 'title': 'x' * 501},
            {'type': 'book', 'title': 'X', 'year': 3000},
            {'type': 'book', 'title': 'X', 'details': {'isbn13': '9782070612757'}},
            {'type': 'film', 'title': 'X', 'details': {'imdb_id': 'nope'}},
            {'type': 'series', 'title': 'X', 'details': {'source_status': 'paused'}},
            {'type': 'book', 'title': 'X', 'source': 'tmdb'},
        ]
        for data in cases:
            with self.subTest(data=data):
                self.assertEqual(self.client.post(WORKS, data, format='json').status_code, 400)

    def test_a_manual_book_with_a_known_isbn_returns_the_catalogued_one(self):
        known = Work.objects.create(type='book', title='Le Petit Prince', source='openlibrary')
        BookDetails.objects.create(work=known, isbn13='9782070612758')
        data = self.create({'type': 'book', 'title': 'Petit prince', 'details': {'isbn13': '9782070612758'}},
                           expected=200)
        self.assertEqual(data['id'], str(known.pk))

    def test_two_manual_works_with_the_same_title_are_allowed(self):
        first = self.create({'type': 'film', 'title': 'Home movie', 'year': 2020})
        second = self.create({'type': 'film', 'title': 'Home movie', 'year': 2020})
        self.assertNotEqual(first['id'], second['id'])

    def test_the_app_can_choose_the_id_and_retry(self):
        """Offline creation: the id comes from the phone, a retry is not a duplicate."""
        work_id = str(uuid.uuid4())
        first = self.create({'id': work_id, 'type': 'book', 'title': 'Hors ligne'})
        self.assertEqual(first['id'], work_id)
        again = self.create({'id': work_id, 'type': 'book', 'title': 'Hors ligne'}, expected=200)
        self.assertEqual(again['id'], work_id)
        response = self.client.post(WORKS, {'id': work_id, 'type': 'film', 'title': 'Autre'}, format='json')
        self.assertEqual(response.status_code, 400)


class WorkDetailTests(CatalogApiTestCase):
    def test_get_a_work_with_its_details_and_artwork(self):
        work = self.create({'type': 'film', 'title': 'Primer', 'year': 2004, 'genres': ['Science-fiction'],
                            'details': {'directors': ['Shane Carruth']}})
        artwork = Artwork.objects.get(work_id=work['id'])
        artwork.status, artwork.image, artwork.thumbnail = 'ok', 'artwork/' + 'a' * 64 + '.webp', 'artwork/t.webp'
        artwork.width, artwork.height = 600, 900
        artwork.save()

        data = self.client.get(detail_url(work['id'])).json()
        self.assertEqual(data['people'], ['Shane Carruth'])
        self.assertEqual(data['genres'], ['Science-fiction'])
        self.assertEqual(data['artwork']['status'], 'ok')
        self.assertTrue(data['artwork']['url'].endswith('/media/artwork/' + 'a' * 64 + '.webp'))
        self.assertTrue(data['artwork']['url'].startswith('http'))

    def test_unknown_work_is_a_404(self):
        response = self.client.get(detail_url(uuid.uuid4()))
        self.assertEqual(response.status_code, 404)
        self.assertEqual(response.json()['code'], 'not_found')
