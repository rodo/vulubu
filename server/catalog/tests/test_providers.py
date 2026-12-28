"""Each provider, with recorded answers: parsing, 404, 429, 5xx, timeout, missing key."""
import requests
from django.test import TestCase

from catalog.models import LookupCache
from catalog.providers import registry
from catalog.providers.books import GoogleBooksProvider, OpenLibraryProvider
from catalog.providers.http import ProviderError, ProviderUnavailable, check_artwork_url
from catalog.providers.screen import OmdbProvider, TmdbMovieProvider, TmdbTvProvider, TvmazeProvider

from .helpers import MockedProviders, url, with_keys, without_keys


class OpenLibraryTests(MockedProviders, TestCase):
    def test_search_by_title_and_author(self):
        self.mock_json('openlibrary', '/search.json', 'openlibrary_search_dune.json')
        results = OpenLibraryProvider().search('Dune', author='Herbert')
        self.assertEqual([c.title for c in results], ['Dune', 'Dune Messiah'])
        dune = results[0]
        self.assertEqual((dune.year, dune.people, dune.external_id), (1965, ['Frank Herbert'], 'OL893415W'))
        self.assertEqual(dune.details['openlibrary_id'], 'OL893415W')
        # A work has many editions: the ISBN-13 of the best one in the search language
        self.assertEqual((dune.details['isbn13'], dune.details['isbn10']), ('9782266320481', '2266320483'))
        self.assertIsNone(results[1].details['isbn13'])  # its best edition has no ISBN
        self.assertEqual(dune.details['publisher'], 'Chilton Books')
        self.assertEqual(dune.details['collection'], 'Dune Chronicles')  # series_name (issue #39)
        self.assertIsNone(results[1].details['collection'])
        self.assertEqual(dune.artwork_url, url('openlibrary_covers', '/b/id/11481354-L.jpg?default=false'))
        request = self.http.calls[0].request
        self.assertIn('title=Dune', request.url)
        self.assertIn('author=Herbert', request.url)
        self.assertIn('lang=fr', request.url)
        self.assertIn('editions.isbn', request.url)
        self.assertTrue(request.headers['User-Agent'].startswith('vulubu/'))

    def test_search_by_isbn_keeps_the_isbn(self):
        self.mock_json('openlibrary', '/search.json', 'openlibrary_search_isbn.json')
        [book] = OpenLibraryProvider().search_isbn('9782070612758')
        self.assertEqual(book.external_id, 'isbn:9782070612758')
        self.assertEqual((book.details['isbn13'], book.details['isbn10']), ('9782070612758', '2070612759'))
        self.assertEqual(book.artwork_url, url('openlibrary_covers', '/b/isbn/9782070612758-L.jpg?default=false'))

    def test_edition_isbn10_only_is_converted(self):
        self.mock_json('openlibrary', '/search.json', {'docs': [{
            'key': '/works/OL893415W', 'title': 'Dune',
            'editions': {'docs': [{'key': '/books/OL1M', 'isbn': ['bad', '0441013597']}]},
        }]})
        [dune] = OpenLibraryProvider().search('Dune', language='en')
        self.assertEqual(dune.details['isbn13'], '9780441013593')
        self.assertEqual(dune.external_id, 'OL893415W')  # still the work, not the edition
        self.assertIn('lang=en', self.http.calls[0].request.url)

    def test_answers_are_cached(self):
        self.mock_json('openlibrary', '/search.json', 'openlibrary_search_dune.json')
        OpenLibraryProvider().search('Dune')
        OpenLibraryProvider().search('DUNE')
        self.assertEqual(len(self.http.calls), 1)
        self.assertTrue(LookupCache.objects.filter(provider='openlibrary', query_key='q:dune|lang:fr').exists())

    def test_404_means_no_result(self):
        self.mock_status('openlibrary', '/search.json', 404)
        self.assertEqual(OpenLibraryProvider().search('Dune'), [])

    def test_429_and_5xx_are_temporary(self):
        self.mock_status('openlibrary', '/search.json', 429, {'Retry-After': '120'})
        with self.assertRaises(ProviderUnavailable) as ctx:
            OpenLibraryProvider().search('Dune')
        self.assertEqual(ctx.exception.retry_after, 120)
        self.http.reset()
        self.mock_status('openlibrary', '/search.json', 503)
        with self.assertRaises(ProviderUnavailable):
            OpenLibraryProvider().search('Dune 2')
        self.assertFalse(LookupCache.objects.exists())  # errors are not cached

    def test_timeout_is_temporary(self):
        self.http.add('GET', url('openlibrary', '/search.json'), body=requests.Timeout('slow'))
        with self.assertRaises(ProviderUnavailable):
            OpenLibraryProvider().search('Dune')

    def test_invalid_json_is_an_error(self):
        self.http.add('GET', url('openlibrary', '/search.json'), body='<html>', status=200)
        with self.assertRaises(ProviderError):
            OpenLibraryProvider().search('Dune')


class GoogleBooksTests(MockedProviders, TestCase):
    @with_keys
    def test_search(self):
        self.mock_json('googlebooks', '/volumes', 'googlebooks_search.json')
        [book] = GoogleBooksProvider().search('Dune', author='Herbert')
        self.assertEqual(book.title, 'Dune : Le cycle de Dune 1')
        self.assertEqual((book.year, book.original_language, book.genres), (2005, 'fr', ['Fiction']))
        self.assertEqual(book.details['isbn13'], '9782266155915')
        self.assertEqual(book.details['page_count'], 832)
        self.assertEqual(book.synopsis, 'Sur Arrakis, la planète des sables…')
        self.assertTrue(book.artwork_url.startswith('https://books.google.com/'))
        self.assertNotIn('edge=curl', book.artwork_url)
        self.assertIn('key=test-google-key', self.http.calls[0].request.url)

    @without_keys
    def test_skipped_without_key(self):
        self.assertFalse(GoogleBooksProvider().is_configured())
        self.assertEqual([p.key for p in registry.chain('book')], ['openlibrary', 'bnf'])


class TmdbTests(MockedProviders, TestCase):
    @with_keys
    def test_movie_search_is_enriched_with_directors(self):
        self.mock_json('tmdb', '/search/movie', 'tmdb_search_movie.json')
        self.mock_json('tmdb', '/movie/438631', 'tmdb_movie_438631.json')
        self.mock_json('tmdb', '/movie/841', 'tmdb_movie_841.json')
        results = TmdbMovieProvider().search('Dune', language='fr')
        self.assertEqual([(c.year, c.people) for c in results],
                         [(2021, ['Denis Villeneuve']), (1984, ['David Lynch'])])
        dune = results[0]
        self.assertEqual(dune.details['imdb_id'], 'tt1160419')
        self.assertEqual(dune.details['cast_members'][:2], ['Timothée Chalamet', 'Zendaya'])  # credits order
        self.assertEqual(len(dune.details['cast_members']), 5)
        self.assertEqual(dune.details['countries'], ['US', 'CA'])
        self.assertEqual(dune.artwork_url, url('tmdb_images', '/qpyaW4xUPeIiYA5ckg5zAZFHvsb.jpg'))
        self.assertIsNone(results[1].artwork_url)
        search = self.calls_to('tmdb', '/search/movie')[0].request
        self.assertEqual(search.headers['Authorization'], 'Bearer test-tmdb-token')
        self.assertIn('language=fr-FR', search.url)

    @with_keys
    def test_tv_details(self):
        self.mock_json('tmdb', '/tv/1399', 'tmdb_tv_1399.json')
        series = TmdbTvProvider().details('1399', language='en')
        self.assertEqual((series.title, series.original_title), ('Le Trône de fer', 'Game of Thrones'))
        self.assertEqual(series.people, ['David Benioff', 'D. B. Weiss'])
        d = series.details
        self.assertEqual((d['first_year'], d['last_year'], d['season_count'], d['episode_count']), (2011, 2019, 8, 73))
        self.assertEqual((d['network'], d['source_status'], d['episode_runtime_minutes']), ('HBO', 'ended', 60))
        self.assertIn('language=en-US', self.http.calls[0].request.url)

    @without_keys
    def test_skipped_without_key(self):
        self.assertEqual(registry.chain('film'), [])
        self.assertEqual([p.key for p in registry.chain('series')], ['tvmaze'])


class OmdbTests(MockedProviders, TestCase):
    @with_keys
    def test_search_and_details(self):
        self.mock_json('omdb', '/', 'omdb_tt1160419.json')
        film = OmdbProvider().details('tt1160419')
        self.assertEqual((film.year, film.people, film.details['runtime_minutes']), (2021, ['Denis Villeneuve'], 155))
        self.assertEqual(film.genres, ['Action', 'Adventure', 'Drama'])
        self.assertEqual(film.artwork_url, 'https://m.media-amazon.com/images/M/dune.jpg')

    @with_keys
    def test_not_found(self):
        self.mock_json('omdb', '/', 'omdb_not_found.json')
        self.assertIsNone(OmdbProvider().details('tt0000001'))
        self.assertEqual(OmdbProvider().search('zzzz'), [])


class TvmazeTests(MockedProviders, TestCase):
    def test_search_needs_no_key(self):
        self.mock_json('tvmaze', '/search/shows', 'tvmaze_search.json')
        [show] = TvmazeProvider().search('Game of Thrones')
        self.assertEqual((show.title, show.year, show.details['network']), ('Game of Thrones', 2011, 'HBO'))
        self.assertEqual(show.details['imdb_id'], 'tt0944947')
        self.assertEqual(show.synopsis, 'Based on the bestselling book series A Song of Ice and Fire.')
        self.assertTrue(show.artwork_url.startswith('https://static.tvmaze.com/'))

    def test_details_count_seasons_and_episodes(self):
        self.mock_json('tvmaze', '/shows/82', 'tvmaze_show_82.json')
        show = TvmazeProvider().details('82')
        self.assertEqual((show.details['season_count'], show.details['episode_count']), (3, 26))
        self.assertEqual(show.details['cast_members'], ['Peter Dinklage', 'Emilia Clarke'])


class ArtworkUrlCheckTests(TestCase):
    def test_only_https_urls_of_known_hosts(self):
        check_artwork_url('https://covers.openlibrary.org/b/isbn/9782070612758-L.jpg')
        check_artwork_url('https://ia800505.us.archive.org/view_archive.php?x=1')
        check_artwork_url('https://image.tmdb.org/t/p/w780/a.jpg')
        for bad in ['http://image.tmdb.org/a.jpg', 'https://evil.example/a.jpg', 'https://image.tmdb.org.evil.example/a',
                    'https://127.0.0.1/a.jpg', 'file:///etc/passwd', 'https://notarchive.org/a.jpg']:
            with self.subTest(url=bad), self.assertRaises(ProviderError):
                check_artwork_url(bad)
