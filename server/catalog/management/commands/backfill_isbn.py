"""Give an ISBN to the catalogued books that have none, from their provider (issue #42).

Books added from an Open Library title search had no ISBN until the search asked
for the best edition's one. For each book without ISBN but with an Open Library
or Google Books id, ask that provider again and keep the ISBN it gives, unless
another book already has it.
"""
from django.core.management.base import BaseCommand
from django.db import IntegrityError, transaction

from catalog.models import BookDetails, WorkType
from catalog.normalize import isbn13_to_10
from catalog.providers import registry
from catalog.providers.http import ProviderError, ProviderUnavailable

# Stored identifier → provider, most reliable first.
ID_FIELDS = [('openlibrary_id', 'openlibrary'), ('googlebooks_id', 'googlebooks')]


class Command(BaseCommand):
    help = 'Give an ISBN to the books without one, from their Open Library or Google Books id.'

    def add_arguments(self, parser):
        parser.add_argument('--dry-run', action='store_true', help='Show what would change, change nothing.')
        parser.add_argument('--limit', type=int, help='Handle at most this many books.')
        parser.add_argument('--language', default='fr', help='Preferred edition language (default: fr).')

    def handle(self, *args, dry_run=False, limit=None, language='fr', **options):
        books = (BookDetails.objects.filter(isbn13__isnull=True)
                 .exclude(openlibrary_id__isnull=True, googlebooks_id__isnull=True)
                 .select_related('work').order_by('work_id'))
        if limit:
            books = books[:limit]
        counts = {'updated': 0, 'not_found': 0, 'taken': 0, 'failed': 0}
        for book in books:
            try:
                isbn13 = self.find_isbn(book, language)
            except ProviderUnavailable as error:
                self.stderr.write(f'Provider unavailable, stopping: {error}')
                break
            except ProviderError as error:
                counts['failed'] += 1
                self.stderr.write(f'{book.work_id} {book.work.title!r}: {error}')
                continue
            if not isbn13:
                counts['not_found'] += 1
                continue
            if BookDetails.objects.filter(isbn13=isbn13).exists():
                counts['taken'] += 1
                self.stdout.write(f'{book.work_id} {book.work.title!r}: {isbn13} already on another book')
                continue
            self.stdout.write(f'{book.work_id} {book.work.title!r}: {isbn13}')
            if dry_run:
                counts['updated'] += 1
                continue
            book.isbn13, book.isbn10 = isbn13, isbn13_to_10(isbn13)
            try:
                with transaction.atomic():
                    book.save(update_fields=['isbn13', 'isbn10'])
            except IntegrityError:  # taken meanwhile
                counts['taken'] += 1
                continue
            counts['updated'] += 1
        verb = 'would update' if dry_run else 'updated'
        self.stdout.write(
            f"{counts['updated']} {verb}, {counts['not_found']} without ISBN at the provider, "
            f"{counts['taken']} ISBN already taken, {counts['failed']} failed"
        )

    def find_isbn(self, book, language):
        for field, source in ID_FIELDS:
            external_id = getattr(book, field)
            provider = registry.by_source(WorkType.BOOK, source) if external_id else None
            if provider is None:
                continue
            candidate = provider.details(external_id, language)
            if candidate and candidate.details.get('isbn13'):
                return candidate.details['isbn13']
        return None
