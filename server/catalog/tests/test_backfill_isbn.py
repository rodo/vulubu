"""The backfill_isbn command: an ISBN for the books without one, providers mocked."""
from io import StringIO

from django.core.management import call_command
from django.test import TestCase

from catalog.models import BookDetails, Source, Work, WorkType

from .helpers import MockedProviders, with_keys

DUNE_OL = {'docs': [{
    'key': '/works/OL893415W', 'title': 'Dune',
    'editions': {'docs': [{'key': '/books/OL1M', 'isbn': ['9782266320481']}]},
}]}


def book(title, **details):
    work = Work.objects.create(type=WorkType.BOOK, title=title, source=Source.OPENLIBRARY)
    return BookDetails.objects.create(work=work, **details)


class BackfillIsbnTests(MockedProviders, TestCase):
    def run_command(self, *args):
        out = StringIO()
        call_command('backfill_isbn', *args, stdout=out, stderr=StringIO())
        return out.getvalue()

    def test_gives_the_open_library_isbn(self):
        self.mock_json('openlibrary', '/search.json', DUNE_OL)
        dune = book('Dune', openlibrary_id='OL893415W')
        output = self.run_command()
        dune.refresh_from_db()
        self.assertEqual((dune.isbn13, dune.isbn10), ('9782266320481', '2266320483'))
        self.assertIn('1 updated', output)
        self.assertIn('q=key%3A%2Fworks%2FOL893415W', self.http.calls[0].request.url)

    def test_dry_run_changes_nothing(self):
        self.mock_json('openlibrary', '/search.json', DUNE_OL)
        dune = book('Dune', openlibrary_id='OL893415W')
        output = self.run_command('--dry-run')
        dune.refresh_from_db()
        self.assertIsNone(dune.isbn13)
        self.assertIn('1 would update', output)

    @with_keys
    def test_falls_back_to_google_books(self):
        self.mock_json('googlebooks', '/volumes/B1hSG45JCX4C', {
            'id': 'B1hSG45JCX4C',
            'volumeInfo': {'title': 'Dune', 'industryIdentifiers': [{'type': 'ISBN_10', 'identifier': '2266155911'}]},
        })
        dune = book('Dune', googlebooks_id='B1hSG45JCX4C')
        self.run_command()
        dune.refresh_from_db()
        self.assertEqual(dune.isbn13, '9782266155915')

    def test_keeps_an_isbn_already_on_another_book(self):
        self.mock_json('openlibrary', '/search.json', DUNE_OL)
        book('Dune (poche)', isbn13='9782266320481')
        dune = book('Dune', openlibrary_id='OL893415W')
        output = self.run_command()
        dune.refresh_from_db()
        self.assertIsNone(dune.isbn13)
        self.assertIn('1 ISBN already taken', output)

    def test_skips_books_with_an_isbn_or_no_provider_id(self):
        book('Dune', isbn13='9782266320481', openlibrary_id='OL893415W')
        book('Manual book')
        output = self.run_command()
        self.assertEqual(len(self.http.calls), 0)
        self.assertIn('0 updated', output)

    def test_stops_when_the_provider_is_unavailable(self):
        self.mock_status('openlibrary', '/search.json', 429, {'Retry-After': '120'})
        book('Dune', openlibrary_id='OL893415W')
        book('Dune Messiah', openlibrary_id='OL15358691W')
        self.run_command()
        self.assertEqual(len(self.http.calls), 1)
