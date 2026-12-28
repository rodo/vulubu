"""Issue #24: the form of a book (novel, short stories, essay…), a PostgreSQL ENUM."""
from django.db import DataError, connection, transaction
from django.test import SimpleTestCase, TestCase

from catalog.book_kind import guess_book_kind
from catalog.models import BookDetails, BookKind, Work
from catalog.providers.books import GoogleBooksProvider, OpenLibraryProvider

from .helpers import MockedProviders, with_keys
from .test_api import CatalogApiTestCase, detail_url as detail
from .test_book_details import book


class GuessTests(SimpleTestCase):
    def test_a_clear_form(self):
        cases = {
            ('Comics & Graphic Novels',): 'comic',
            ('Fiction', 'Manga', 'Comic books, strips, etc.'): 'manga',
            ('Poetry',): 'poetry',
            ('Drama',): 'theatre',
            ('Fiction', 'Short stories'): 'short_stories',
            ('Biography',): 'biography',
            ('Autobiography',): 'memoir',
            ('Cooking',): 'practical',
            ('Essais',): 'essay',
        }
        for labels, expected in cases.items():
            with self.subTest(labels):
                self.assertEqual(guess_book_kind(labels), expected)

    def test_fiction_alone_is_a_novel(self):
        self.assertEqual(guess_book_kind(['Fiction']), 'novel')
        self.assertEqual(guess_book_kind(['Fiction', 'Science fiction', 'History']), 'novel')

    def test_nothing_when_unclear_or_thematic(self):
        for labels in ([], None, ['History'], ['Biography & Autobiography'], ['Poetry', 'Essays'],
                       ['Travel'], ['Science fiction']):
            with self.subTest(labels):
                self.assertIsNone(guess_book_kind(labels))

    def test_the_choices_are_the_enum_of_the_migration(self):
        from importlib import import_module
        migration = import_module('catalog.migrations.0007_book_kind')
        self.assertEqual(migration.BOOK_KINDS, tuple(BookKind.values))


class EnumTests(TestCase):
    def test_the_column_is_the_enum(self):
        work = book()
        BookDetails.objects.filter(work=work).update(kind=BookKind.POETRY)
        self.assertEqual(BookDetails.objects.get(work=work).kind, 'poetry')
        self.assertEqual(BookDetails.objects.filter(kind='poetry').count(), 1)
        with connection.cursor() as cursor:
            cursor.execute("SELECT enum_range(NULL::book_kind)::text[]")
            self.assertEqual(cursor.fetchone()[0], BookKind.values)

    def test_the_database_refuses_another_value(self):
        work = book()
        with self.assertRaises(DataError), transaction.atomic():
            with connection.cursor() as cursor:
                cursor.execute("UPDATE catalog_book_details SET kind = 'cookbook' WHERE work_id = %s", [work.pk])


class ApiTests(CatalogApiTestCase):
    def test_a_manual_book_with_its_form(self):
        created = self.create({'type': 'book', 'title': 'Mon carnet', 'details': {'kind': 'diary_letters'}})
        self.assertEqual(created['details']['kind'], 'diary_letters')
        self.assertEqual(self.client.get(detail(created['id'])).json()['details']['kind'], 'diary_letters')
        self.assertEqual(Work.objects.get(pk=created['id']).book_details.kind, 'diary_letters')

    def test_an_unknown_form_is_a_400(self):
        body = self.create({'type': 'book', 'title': 'Mon carnet', 'details': {'kind': 'cookbook'}}, 400)
        self.assertIn('kind', body['errors']['details'])

    def test_a_book_without_form(self):
        created = self.create({'type': 'book', 'title': 'Mon carnet'})
        self.assertIsNone(created['details']['kind'])


class FillTests(CatalogApiTestCase):
    def mine(self, work):
        import uuid

        from entries.models import Entry
        Entry.objects.create(id=uuid.uuid4(), user=self.user, work=work, work_type='book', status='planned')

    def patch(self, work, details, expected=200):
        response = self.client.patch(detail(work.pk), {'details': details}, format='json')
        self.assertEqual(response.status_code, expected, response.content)
        return response.json()

    def test_a_reader_fills_the_missing_form(self):
        work = book()
        self.mine(work)
        self.assertEqual(self.patch(work, {'kind': 'novel'})['details']['kind'], 'novel')
        work.book_details.refresh_from_db()
        self.assertEqual(work.book_details.kind, 'novel')

    def test_a_reader_never_replaces_the_form(self):
        work = book()
        BookDetails.objects.filter(work=work).update(kind='essay')
        self.mine(work)
        body = self.patch(work, {'kind': 'novel'}, 400)
        self.assertEqual(body['code'], 'already_set')

    def test_an_unknown_form(self):
        work = book()
        self.mine(work)
        self.patch(work, {'kind': 'cookbook'}, 400)


class ProviderTests(MockedProviders, TestCase):
    @with_keys
    def test_google_books_categories(self):
        self.mock_json('googlebooks', '/volumes', 'googlebooks_search.json')
        [found] = GoogleBooksProvider().search('Dune', author='Herbert')
        self.assertEqual(found.details['kind'], 'novel')

    def test_open_library_subjects(self):
        self.mock_json('openlibrary', '/search.json', {'docs': [
            {'key': '/works/OL1W', 'title': 'Watchmen', 'subject': ['Comic books, strips, etc.', 'Superheroes']},
            {'key': '/works/OL2W', 'title': 'Sapiens', 'subject': ['History', 'Civilization']},
        ]})
        found = OpenLibraryProvider().search('x')
        self.assertEqual([c.details['kind'] for c in found], ['comic', None])
