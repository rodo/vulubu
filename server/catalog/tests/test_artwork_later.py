"""Issue #174: the BnF covers, and the later tries of a work without artwork."""
from datetime import timedelta
from io import StringIO

import responses
from django.core.management import call_command
from django.utils import timezone

from catalog import services
from catalog.models import Artwork
from catalog.tasks import retry_artwork
from vulubu.testing import VulubuTestCase, image_bytes

from .helpers import MockedProviders, url, without_keys
from .test_artwork import COVER_URL, make_work

ARK = 'ark:/12148/cb473459908'   # the record of bnf_isbn_recent.xml
BNF_COVER = f'https://catalogue.bnf.fr/couverture?appName=NE&idArk={ARK}&couverture=1'
RECENT_ISBN = '9782378803759'
RECENT_COVER = url('openlibrary_covers', f'/b/isbn/{RECENT_ISBN}-L.jpg?default=false')


class Mocks(MockedProviders, VulubuTestCase):
    def mock_image(self, image_url, body=None, status=200, content_type='image/jpeg'):
        self.http.add(responses.GET, image_url, body=image_bytes() if body is None else body, status=status,
                      content_type=content_type)

    def mock_no_bnf_cover(self, cover=BNF_COVER):
        # What the BnF answers for a record without cover: a 500 HTML page.
        self.mock_image(cover, b'<html><body>Erreur</body></html>', status=500,
                        content_type='text/html;charset=UTF-8')

    def artwork(self, work):
        return Artwork.objects.get(work=work)

    def forget_jobs(self):
        # In the worker, a running job no longer holds its queueing lock.
        self.procrastinate.connector.reset()


@without_keys
class BnfCoverTests(Mocks):
    def test_a_book_from_the_bnf_tries_its_cover_first(self):
        work = make_work(source_url=BNF_COVER, provider='bnf', isbn13=RECENT_ISBN, bnf_id=ARK)
        self.mock_image(BNF_COVER)
        self.assertEqual(services.fetch_artwork(work.pk), (services.ArtworkOutcome.DONE, None))
        artwork = self.artwork(work)
        self.assertEqual((artwork.status, artwork.provider, artwork.source_url), ('ok', 'bnf', BNF_COVER))
        self.assertEqual(len(self.http.calls), 1)

    def test_no_cover_at_the_bnf_is_no_error(self):
        # 500 with an HTML page: no cover, never a provider to ask again; Open Library is next.
        work = make_work(source_url=BNF_COVER, provider='bnf', isbn13=RECENT_ISBN, bnf_id=ARK)
        self.mock_no_bnf_cover()
        self.mock_image(RECENT_COVER)
        self.assertEqual(services.fetch_artwork(work.pk), (services.ArtworkOutcome.DONE, None))
        artwork = self.artwork(work)
        self.assertEqual((artwork.status, artwork.provider, artwork.last_error), ('ok', 'openlibrary', None))

    def test_no_cover_anywhere(self):
        work = make_work(source_url=BNF_COVER, provider='bnf', isbn13=RECENT_ISBN, bnf_id=ARK)
        self.mock_no_bnf_cover()
        self.mock_image(RECENT_COVER, b'', status=404)
        self.assertEqual(services.fetch_artwork(work.pk), (services.ArtworkOutcome.DONE, None))
        self.assertEqual(self.artwork(work).status, 'none')
        # Its ark is known: never looked for again by ISBN.
        self.assertFalse(any('/SRU' in c.request.url for c in self.http.calls))

    def test_a_real_bnf_failure_is_asked_again(self):
        work = make_work(source_url=BNF_COVER, provider='bnf', isbn13=RECENT_ISBN, bnf_id=ARK)
        self.mock_image(BNF_COVER, b'', status=503, content_type='text/plain')
        self.mock_image(RECENT_COVER, b'', status=404)
        self.assertEqual(services.fetch_artwork(work.pk)[0], services.ArtworkOutcome.RETRY)
        self.assertEqual(self.artwork(work).status, 'pending')

    def test_the_html_page_means_no_cover_at_the_bnf_only(self):
        work = make_work(isbn13='9782070612758')
        self.mock_image(COVER_URL, b'<html></html>', status=500, content_type='text/html')
        self.mock_xml('bnf', '/SRU', 'bnf_not_found.xml')
        self.assertEqual(services.fetch_artwork(work.pk)[0], services.ArtworkOutcome.RETRY)

    def test_another_book_finds_its_ark_by_isbn_last(self):
        work = make_work(isbn13=RECENT_ISBN)
        self.mock_image(RECENT_COVER, b'', status=404)
        self.mock_xml('bnf', '/SRU', 'bnf_isbn_recent.xml')
        self.mock_image(BNF_COVER)
        services.fetch_artwork(work.pk)
        artwork = self.artwork(work)
        self.assertEqual((artwork.status, artwork.provider, artwork.source_url), ('ok', 'bnf', BNF_COVER))
        self.assertEqual(self.http.calls[0].request.url, RECENT_COVER)   # Open Library first

    def test_a_book_without_isbn_nor_ark_never_asks_the_bnf(self):
        work = make_work()
        services.fetch_artwork(work.pk)
        self.assertEqual(self.artwork(work).status, 'none')
        self.assertEqual(len(self.http.calls), 0)


@without_keys
class LaterTriesTests(Mocks):
    def later_jobs(self):
        return self.jobs_of('retry_artwork')

    def assert_scheduled_in(self, work, days):
        [job] = self.later_jobs()
        self.assertEqual(job['args'], {'work_id': str(work.pk)})
        self.assertEqual(job['queueing_lock'], f'artwork-later:{work.pk}')
        self.assertEqual(timezone.localtime(job['scheduled_at']).date(), timezone.localdate() + timedelta(days=days))
        self.assertEqual(self.artwork(work).next_fetch_at, job['scheduled_at'])

    def test_a_work_without_artwork_is_tried_3_times_more(self):
        work = make_work(isbn13='9782070612758')
        self.mock_image(COVER_URL, b'', status=404)
        self.mock_xml('bnf', '/SRU', 'bnf_not_found.xml')
        services.fetch_artwork(work.pk)
        self.assertEqual((self.artwork(work).status, self.artwork(work).retries), ('none', 0))
        self.assert_scheduled_in(work, 1)

        for retries, days in ((1, 7), (2, 30)):
            self.forget_jobs()
            retry_artwork(str(work.pk))
            self.assertEqual((self.artwork(work).status, self.artwork(work).retries), ('none', retries))
            self.assert_scheduled_in(work, days)

        self.forget_jobs()
        retry_artwork(str(work.pk))
        artwork = self.artwork(work)
        self.assertEqual((artwork.status, artwork.retries, artwork.next_fetch_at), ('none', 3, None))
        self.assertEqual(self.later_jobs(), [])

    def test_an_error_is_tried_again_later_with_fresh_attempts(self):
        work = make_work(isbn13='9782070612758')
        self.mock_image(COVER_URL, b'not an image' * 200)
        self.mock_xml('bnf', '/SRU', 'bnf_not_found.xml')
        for _ in range(3):
            services.fetch_artwork(work.pk)
        self.assertEqual((self.artwork(work).status, self.artwork(work).attempts), ('error', 3))
        self.assert_scheduled_in(work, 1)

        self.forget_jobs()
        self.assertEqual(services.retry_artwork(work.pk)[0], services.ArtworkOutcome.RETRY)
        self.assertEqual((self.artwork(work).status, self.artwork(work).attempts), ('pending', 1))

    def test_found_later(self):
        work = make_work(isbn13='9782070612758')
        self.mock_image(COVER_URL, b'', status=404)
        self.mock_xml('bnf', '/SRU', 'bnf_not_found.xml')
        services.fetch_artwork(work.pk)

        self.http.replace(responses.GET, COVER_URL, body=image_bytes(), content_type='image/jpeg')
        self.forget_jobs()
        retry_artwork(str(work.pk))
        artwork = self.artwork(work)
        self.assertEqual((artwork.status, artwork.next_fetch_at, artwork.retries), ('ok', None, 1))
        self.assertEqual(self.later_jobs(), [])

    def test_an_artwork_found_meanwhile_is_never_touched(self):
        work = make_work(isbn13='9782070612758')
        Artwork.objects.filter(work=work).update(status='ok', image='artwork/a.webp', thumbnail='artwork/a-200.webp')
        self.assertEqual(services.retry_artwork(work.pk), (services.ArtworkOutcome.DONE, None))
        self.assertEqual(self.artwork(work).retries, 0)
        self.assertEqual(len(self.http.calls), 0)

    def test_a_temporary_failure_is_not_a_later_try(self):
        work = make_work(isbn13='9782070612758')
        self.mock_image(COVER_URL, b'', status=503)
        self.mock_xml('bnf', '/SRU', 'bnf_not_found.xml')
        services.fetch_artwork(work.pk)
        self.assertEqual(self.artwork(work).status, 'pending')
        self.assertEqual(self.later_jobs(), [])

    def test_one_later_try_at_a_time(self):
        work = make_work(isbn13='9782070612758')
        self.mock_image(COVER_URL, b'', status=404)
        self.mock_xml('bnf', '/SRU', 'bnf_not_found.xml')
        services.fetch_artwork(work.pk)
        scheduled = self.artwork(work).next_fetch_at
        services.fetch_artwork(work.pk)   # e.g. fetched again by the command
        self.assertEqual(len(self.later_jobs()), 1)
        self.assertEqual(self.artwork(work).next_fetch_at, scheduled)


class RetryCommandTests(Mocks):
    def setUp(self):
        super().setUp()
        self.none = make_work(isbn13='9782070612758')
        self.error = make_work(isbn13='9782378803759')
        self.ok = make_work(isbn13='9782081510432')
        self.pending = make_work()
        Artwork.objects.filter(work=self.none).update(status='none', retries=3)
        Artwork.objects.filter(work=self.error).update(status='error', attempts=3)
        Artwork.objects.filter(work=self.ok).update(status='ok', image='artwork/a.webp', thumbnail='artwork/a-200.webp')

    def run_command(self, *args):
        out = StringIO()
        call_command('retry_artwork', *args, stdout=out)
        return out.getvalue()

    def test_every_work_without_artwork_is_fetched_once_more(self):
        self.assertIn('2 artwork scheduled', self.run_command())
        jobs = self.jobs_of('fetch_artwork')
        self.assertEqual({job['args']['work_id'] for job in jobs}, {str(self.none.pk), str(self.error.pk)})
        latest = timezone.now() + timedelta(hours=6, minutes=1)
        self.assertTrue(all(job['scheduled_at'] <= latest for job in jobs))
        self.assertEqual(self.artwork(self.error).attempts, 0)
        self.assertEqual(len(self.http.calls), 0)

    def test_dry_run(self):
        self.assertIn('2 artwork to fetch', self.run_command('--dry-run'))
        self.assertEqual(self.jobs, [])
        self.assertEqual(self.artwork(self.error).attempts, 3)
