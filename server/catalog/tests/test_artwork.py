"""The artwork task (specifications.md § 3.4): providers in order, retries, checks."""
import requests
import responses
from django.core.files.storage import default_storage
from PIL import Image

from catalog import services
from catalog.models import Artwork, BookDetails, FilmDetails, SeriesDetails, Work
from catalog.tasks import fetch_artwork
from vulubu.testing import VulubuTestCase, image_bytes

from .helpers import MockedProviders, url, with_keys, without_keys

COVER_URL = url('openlibrary_covers', '/b/isbn/9782070612758-L.jpg?default=false')


def make_work(work_type='book', source_url=None, provider=None, **details):
    work = Work.objects.create(type=work_type, title='Le Petit Prince', source='manual')
    model = {'book': BookDetails, 'film': FilmDetails, 'series': SeriesDetails}[work_type]
    model.objects.create(work=work, **details)
    Artwork.objects.create(work=work, kind='cover' if work_type == 'book' else 'poster',
                           source_url=source_url, provider=provider)
    return work


@without_keys
class ArtworkTaskTests(MockedProviders, VulubuTestCase):
    def setUp(self):
        super().setUp()
        # Issue #174: a book without ark is looked for at the BnF by ISBN, last; unknown there.
        self.mock_xml('bnf', '/SRU', 'bnf_not_found.xml')

    def mock_image(self, image_url, body=None, status=200, headers=None):
        self.http.add(responses.GET, image_url, body=image_bytes() if body is None else body, status=status,
                      headers=headers, content_type='image/jpeg')

    def test_cover_is_stored_once_with_a_thumbnail(self):
        work = make_work(isbn13='9782070612758')
        self.mock_image(COVER_URL)
        self.assertEqual(services.fetch_artwork(work.pk), (services.ArtworkOutcome.DONE, None))

        artwork = Artwork.objects.get(work=work)
        self.assertEqual((artwork.status, artwork.provider, artwork.source_url), ('ok', 'openlibrary', COVER_URL))
        self.assertEqual(artwork.image, f'artwork/{artwork.content_sha256}.webp')
        self.assertEqual(artwork.thumbnail, f'artwork/{artwork.content_sha256}-200.webp')
        self.assertEqual((artwork.width, artwork.height), (400, 600))  # ratio kept, narrower than 600
        with default_storage.open(artwork.thumbnail) as stored:
            self.assertEqual(Image.open(stored).size, (200, 300))
        self.assertIsNotNone(artwork.fetched_at)

        # Already OK: nothing is downloaded again.
        self.http.reset()
        services.fetch_artwork(work.pk)
        self.assertEqual(len(self.http.calls), 0)

    def test_large_images_are_reduced_to_600_px(self):
        work = make_work(isbn13='9782070612758')
        self.mock_image(COVER_URL, image_bytes(1200, 1800))
        services.fetch_artwork(work.pk)
        self.assertEqual(Artwork.objects.get(work=work).width, 600)

    def test_redirect_to_an_allowed_host_is_followed(self):
        work = make_work(isbn13='9782070612758')
        target = 'https://ia800100.us.archive.org/view/cover.jpg'
        self.http.add(responses.GET, COVER_URL, status=302, headers={'Location': target})
        self.mock_image(target)
        services.fetch_artwork(work.pk)
        self.assertEqual(Artwork.objects.get(work=work).status, 'ok')

    def test_redirect_to_another_host_is_refused(self):
        work = make_work(isbn13='9782070612758')
        self.http.add(responses.GET, COVER_URL, status=302, headers={'Location': 'https://169.254.169.254/latest'})
        outcome, _delay = services.fetch_artwork(work.pk)
        artwork = Artwork.objects.get(work=work)
        self.assertEqual((outcome, artwork.status), (services.ArtworkOutcome.RETRY, 'pending'))
        self.assertIn('host not allowed', artwork.last_error)
        # The refused host is never called (then the BnF is asked for the ISBN).
        self.assertEqual([c.request.url for c in self.http.calls][0], COVER_URL)
        self.assertFalse(any('169.254' in c.request.url for c in self.http.calls))

    def test_no_cover_anywhere_gives_none(self):
        work = make_work(isbn13='9782070612758')
        self.mock_image(COVER_URL, b'', status=404)
        self.assertEqual(services.fetch_artwork(work.pk), (services.ArtworkOutcome.DONE, None))
        artwork = Artwork.objects.get(work=work)
        self.assertEqual((artwork.status, artwork.image), ('none', None))

    def test_placeholder_pixel_is_rejected(self):
        work = make_work(isbn13='9782070612758')
        self.mock_image(COVER_URL, image_bytes(1, 1, 'GIF', noise=False))
        services.fetch_artwork(work.pk)
        self.assertEqual(Artwork.objects.get(work=work).status, 'none')

    def test_fallback_provider_is_tried(self):
        with with_keys:
            work = make_work(isbn13='9782070612758', googlebooks_id='B1hSG45JCX4C')
            self.mock_image(COVER_URL, b'', status=404)
            self.mock_json('googlebooks', '/volumes/B1hSG45JCX4C', {
                'id': 'B1hSG45JCX4C', 'volumeInfo': {'title': 'Dune', 'imageLinks': {
                    'large': 'http://books.google.com/books/content?id=B1hSG45JCX4C&img=1&zoom=3'}}})
            google_url = 'https://books.google.com/books/content?id=B1hSG45JCX4C&img=1&zoom=3'
            self.mock_image(google_url)
            services.fetch_artwork(work.pk)
        artwork = Artwork.objects.get(work=work)
        self.assertEqual((artwork.status, artwork.provider), ('ok', 'googlebooks'))

    def test_url_found_at_creation_is_tried_first(self):
        poster = url('tmdb_images', '/qpyaW4xUPeIiYA5ckg5zAZFHvsb.jpg')
        work = make_work('film', source_url=poster, provider='tmdb', tmdb_id=438631)
        self.mock_image(poster)
        services.fetch_artwork(work.pk)
        self.assertEqual(Artwork.objects.get(work=work).provider, 'tmdb')
        self.assertEqual(len(self.http.calls), 1)

    def test_series_poster_from_tvmaze(self):
        work = make_work('series', tvmaze_id=82)
        self.mock_json('tvmaze', '/shows/82', 'tvmaze_show_82.json')
        self.mock_image('https://static.tvmaze.com/uploads/images/original_untouched/190/476117.jpg')
        services.fetch_artwork(work.pk)
        self.assertEqual(Artwork.objects.get(work=work).provider, 'tvmaze')

    def test_429_is_retried_after_retry_after(self):
        work = make_work(isbn13='9782070612758')
        self.mock_image(COVER_URL, b'', status=429, headers={'Retry-After': '90'})
        self.assertEqual(services.fetch_artwork(work.pk), (services.ArtworkOutcome.RETRY, 90))
        artwork = Artwork.objects.get(work=work)
        self.assertEqual((artwork.status, artwork.attempts), ('pending', 1))

    def test_timeout_is_retried_with_the_default_delay(self):
        work = make_work(isbn13='9782070612758')
        self.http.add(responses.GET, COVER_URL, body=requests.ConnectTimeout())
        self.assertEqual(services.fetch_artwork(work.pk), (services.ArtworkOutcome.RETRY, 60))

    def test_other_errors_give_up_after_3_attempts(self):
        work = make_work(isbn13='9782070612758')
        self.mock_image(COVER_URL, b'not an image' * 200)
        outcomes = [services.fetch_artwork(work.pk)[0] for _ in range(3)]
        self.assertEqual(outcomes, ['retry', 'retry', 'done'])
        artwork = Artwork.objects.get(work=work)
        self.assertEqual((artwork.status, artwork.attempts), ('error', 3))
        self.assertTrue(artwork.last_error)

    def test_temporary_errors_give_up_after_10_attempts(self):
        work = make_work(isbn13='9782070612758')
        self.mock_image(COVER_URL, b'', status=503)
        outcomes = [services.fetch_artwork(work.pk)[0] for _ in range(10)]
        self.assertEqual(outcomes, ['retry'] * 9 + ['done'])
        self.assertEqual(Artwork.objects.get(work=work).status, 'error')

    def test_the_task_requeues_itself_with_a_delay(self):
        work = make_work(isbn13='9782070612758')
        self.mock_image(COVER_URL, b'', status=429, headers={'Retry-After': '30'})
        fetch_artwork(str(work.pk))
        [job] = self.jobs_of('fetch_artwork')
        self.assertEqual(job['args'], {'work_id': str(work.pk)})
        self.assertEqual(job['queueing_lock'], f'artwork:{work.pk}')
        self.assertIsNotNone(job['scheduled_at'])

    def test_a_work_is_queued_once(self):
        work = make_work(isbn13='9782070612758')
        services.schedule_artwork(work.pk)
        services.schedule_artwork(work.pk)
        self.assertEqual(len(self.jobs_of('fetch_artwork')), 1)
