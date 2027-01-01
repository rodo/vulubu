"""Issue #88: the BnF catalogue for books, and empty answers kept 24 hours only."""
from datetime import timedelta
from urllib.parse import parse_qs, urlparse

import requests
from django.test import TestCase, override_settings
from django.utils import timezone

from catalog import services
from catalog.models import LookupCache
from catalog.providers import registry
from catalog.providers.books import BnfProvider
from catalog.providers.http import (
    NOT_FOUND, ProviderError, ProviderUnavailable, cache_read, cache_write, is_empty, purge_lookup_cache,
)

from .helpers import MockedProviders, with_keys
from .test_api import CatalogApiTestCase

LOOKUP = '/api/v1/works/lookup/'


def query_of(call) -> str:
    return parse_qs(urlparse(call.request.url).query)['query'][0]


class ParsingTests(MockedProviders, TestCase):
    def test_a_recent_book_by_its_isbn13(self):
        self.mock_xml('bnf', '/SRU', 'bnf_isbn_recent.xml')
        [book] = BnfProvider().search_isbn('9782378803759')
        self.assertEqual((book.title, book.year, book.source), ('Veiller sur elle', 2023, 'bnf'))
        self.assertEqual(book.external_id, 'ark:/12148/cb473459908')
        self.assertEqual(book.details['authors'], ['Jean-Baptiste Andrea'])
        self.assertEqual(book.details['publisher'], "l'Iconoclaste")
        self.assertEqual((book.details['page_count'], book.details['kind']), (580, 'novel'))
        self.assertEqual(book.details['isbn13'], '9782378803759')
        self.assertEqual(book.details['bnf_id'], 'ark:/12148/cb473459908')
        # Issue #174: the BnF cover by ark; Open Library's by ISBN comes next through the chain.
        self.assertEqual(book.artwork_url, 'https://catalogue.bnf.fr/couverture?appName=NE'
                                           '&idArk=ark:/12148/cb473459908&couverture=1')
        # Both forms of the ISBN, printed books only.
        query = query_of(self.http.calls[0])
        self.assertIn('bib.isbn any "9782378803759 2378803753"', query)
        self.assertIn('bib.doctype any "a"', query)

    def test_an_old_book_catalogued_with_its_isbn10(self):
        self.mock_xml('bnf', '/SRU', 'bnf_isbn10_folio.xml')
        [book] = BnfProvider().search_isbn('9782070360024')
        self.assertEqual((book.title, book.year), ("L'Étranger", 1971))
        self.assertEqual((book.details['publisher'], book.details['collection']), ('Gallimard', 'Folio'))
        self.assertEqual((book.details['isbn13'], book.details['isbn10']), ('9782070360024', '2070360024'))

    def test_a_search_by_title_and_author(self):
        self.mock_xml('bnf', '/SRU', 'bnf_title_search.xml')
        books = BnfProvider().search('Veiller sur elle', author='Andrea')
        self.assertEqual(len(books), 3)
        self.assertEqual({b.title for b in books}, {'Veiller sur elle'})
        # The large print reissue names its author without role: kept as the author.
        self.assertTrue(all(b.details['authors'] == ['Jean-Baptiste Andrea'] for b in books))
        self.assertEqual(books[0].details['isbn13'], '9782493909930')
        query = query_of(self.http.calls[0])
        self.assertIn('bib.title all "Veiller sur elle" and bib.author all "Andrea"', query)

    def test_quotes_never_break_the_query(self):
        self.mock_xml('bnf', '/SRU', 'bnf_not_found.xml')
        BnfProvider().search('Le "grand" livre\\')
        self.assertIn('bib.title all "Le  grand  livre"', query_of(self.http.calls[0]))

    def test_the_record_by_its_ark(self):
        self.mock_xml('bnf', '/SRU', 'bnf_isbn_recent.xml')
        book = BnfProvider().details('ark:/12148/cb473459908')
        self.assertEqual(book.title, 'Veiller sur elle')
        self.assertIn('bib.persistentid any "ark:/12148/cb473459908"', query_of(self.http.calls[0]))

    def test_not_found(self):
        self.mock_xml('bnf', '/SRU', 'bnf_not_found.xml')
        self.assertEqual(BnfProvider().search_isbn('9791099999999'), [])
        self.assertTrue(LookupCache.objects.get(provider='bnf').empty)

    def test_errors(self):
        cases = [
            ('diagnostic', lambda: self.mock_xml('bnf', '/SRU', 'bnf_diagnostic.xml'), ProviderError),
            ('malformed', lambda: self.mock_xml('bnf', '/SRU', '<srw:searchRetrieveResponse'), ProviderError),
            ('not SRU', lambda: self.mock_xml('bnf', '/SRU', '<html/>'), ProviderError),
            ('503', lambda: self.mock_status('bnf', '/SRU', 503), ProviderUnavailable),
            ('429', lambda: self.mock_status('bnf', '/SRU', 429, {'Retry-After': '60'}), ProviderUnavailable),
            ('timeout', lambda: self.http.add('GET', BnfProvider().base_url + '/SRU',
                                              body=requests.Timeout('slow')), ProviderUnavailable),
        ]
        for i, (name, mock, error) in enumerate(cases):
            with self.subTest(name):
                self.http.reset()
                mock()
                with self.assertRaises(error):
                    BnfProvider().search_isbn(f'978207036002{i}')
        # A failure is never cached.
        self.assertFalse(LookupCache.objects.filter(provider='bnf').exists())


class ChainTests(CatalogApiTestCase):
    def test_the_bnf_answers_when_open_library_does_not_know_the_isbn(self):
        self.mock_json('openlibrary', '/search.json', {'docs': []})
        self.mock_xml('bnf', '/SRU', 'bnf_isbn_recent.xml')
        with with_keys:
            data = self.client.get(LOOKUP, {'type': 'book', 'isbn': '9782378803759'}).json()
        self.assertEqual(data['provider'], 'bnf')
        self.assertEqual(data['external'][0]['external_id'], 'ark:/12148/cb473459908')
        self.assertEqual(self.calls_to('googlebooks'), [])

    def test_open_library_first(self):
        self.mock_json('openlibrary', '/search.json', 'openlibrary_search_isbn.json')
        self.client.get(LOOKUP, {'type': 'book', 'isbn': '9782070612758'})
        self.assertEqual(self.calls_to('bnf'), [])

    def test_order(self):
        self.assertEqual([p.key for p in registry.chain('book')][:2], ['openlibrary', 'bnf'])

    def test_a_book_from_the_bnf_is_kept_with_its_ark(self):
        self.mock_xml('bnf', '/SRU', 'bnf_isbn_recent.xml')
        [candidate] = BnfProvider().search_isbn('9782378803759')
        work, created = services.create_from_candidate(candidate, self.user)
        self.assertTrue(created)
        self.assertEqual((work.source, work.book_details.bnf_id), ('bnf', 'ark:/12148/cb473459908'))
        # § 7: « Source : BnF » on its page.
        shown = self.client.get(f'/api/v1/works/{work.pk}/').json()
        self.assertEqual(shown['attribution'], {'source': 'BnF', 'license': 'Licence Ouverte Etalab 2.0', 'producer': None})
        self.assertEqual(shown['details']['bnf_id'], 'ark:/12148/cb473459908')
        # Found again by its ark (or its ISBN), never twice.
        again, created = services.create_from_candidate(candidate, self.user)
        self.assertFalse(created)
        self.assertEqual(again.pk, work.pk)


class EmptyAnswerTests(TestCase):
    def test_what_is_empty(self):
        for payload in (NOT_FOUND, [], {'docs': []}, {'kind': 'books#volumes', 'totalItems': 0}, {'items': []},
                        {'results': [], 'page': 1}, {'Response': 'False', 'Error': 'Movie not found!'},
                        {'records': []}):
            with self.subTest(payload):
                self.assertTrue(is_empty(payload))
        for payload in ({'docs': [{}]}, [{}], {'id': 1, 'title': 'Dune'}, {'until': 'x'}, {'records': [{}]}):
            with self.subTest(payload):
                self.assertFalse(is_empty(payload))

    def age(self, key, hours):
        LookupCache.objects.filter(query_key=key).update(fetched_at=timezone.now() - timedelta(hours=hours))

    def test_an_empty_answer_is_asked_again_the_next_day(self):
        cache_write('book', 'openlibrary', 'isbn:none', {'docs': []})
        cache_write('book', 'openlibrary', 'isbn:found', {'docs': [{'key': '/works/OL1W'}]})
        self.age('isbn:none', 23)
        self.age('isbn:found', 23)
        self.assertEqual(cache_read('book', 'openlibrary', 'isbn:none'), {'docs': []})
        self.age('isbn:none', 25)
        self.age('isbn:found', 25)
        self.assertIsNone(cache_read('book', 'openlibrary', 'isbn:none'))
        # A real result keeps its 30 days.
        self.assertIsNotNone(cache_read('book', 'openlibrary', 'isbn:found'))

    @override_settings(CATALOG_LOOKUP_EMPTY_CACHE_HOURS=24, CATALOG_LOOKUP_CACHE_HOURS={'datatourisme': 12})
    def test_never_longer_than_the_provider(self):
        cache_write('show', 'datatourisme', 'q:none', {'objects': []})
        self.age('q:none', 13)
        self.assertIsNone(cache_read('show', 'datatourisme', 'q:none'))

    def test_a_result_found_later_replaces_the_empty_answer(self):
        cache_write('book', 'bnf', 'isbn:x', {'records': []})
        cache_write('book', 'bnf', 'isbn:x', {'records': [{'ark': 'a'}]})
        self.assertFalse(LookupCache.objects.get(query_key='isbn:x').empty)

    def test_the_purge_drops_the_old_empty_answers(self):
        cache_write('book', 'openlibrary', 'old-empty', NOT_FOUND)
        cache_write('book', 'openlibrary', 'old-found', {'docs': [{}]})
        cache_write('book', 'openlibrary', 'new-empty', {'docs': []})
        self.age('old-empty', 30)
        self.age('old-found', 30)
        self.assertEqual(purge_lookup_cache(), 1)
        self.assertEqual(sorted(LookupCache.objects.values_list('query_key', flat=True)), ['new-empty', 'old-found'])


class BackfillTests(TestCase):
    """Migration 0009: the empty answers cached before 0008 are marked once."""

    def test_old_empty_answers_are_marked(self):
        from importlib import import_module

        from django.apps import apps

        migration = import_module('catalog.migrations.0009_mark_empty_lookups')
        for key, payload in (('none', {'docs': []}), ('404', NOT_FOUND), ('found', {'docs': [{}]}),
                             ('omdb', {'Response': 'False'}), ('pause', {'until': 'x'})):
            LookupCache.objects.create(work_type='book', provider='openlibrary', query_key=key, payload=payload)
        migration.mark_empty(apps, None)
        self.assertEqual(sorted(LookupCache.objects.filter(empty=True).values_list('query_key', flat=True)),
                         ['404', 'none', 'omdb'])

    def test_the_frozen_copy_matches_the_code(self):
        from importlib import import_module

        migration = import_module('catalog.migrations.0009_mark_empty_lookups')
        for payload in (NOT_FOUND, [], {'docs': []}, {'totalItems': 0}, {'Response': 'False'}, {'records': []},
                        {'docs': [{}]}, [{}], {'id': 1}):
            with self.subTest(payload):
                self.assertEqual(migration.is_empty(payload), is_empty(payload))
