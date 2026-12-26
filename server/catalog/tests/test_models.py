"""The constraints of docs/data-model.md § 5 hold in the database."""
from django.db import IntegrityError, connection, transaction
from django.test import TestCase

from catalog.models import Artwork, BookDetails, FilmDetails, LookupCache, SeriesDetails, Work


def work(type_='book', title='Dune', **extra):
    return Work.objects.create(type=type_, title=title, source='manual', **extra)


class WorkModelTests(TestCase):
    def test_id_defaults_to_a_uuidv7_from_the_database(self):
        w = work()
        self.assertEqual(w.pk.version, 7)

    def test_title_normalized_is_computed_on_save(self):
        w = work(title="L'Écume des jours")
        self.assertEqual(w.title_normalized, 'l ecume des jours')
        w.title = 'Vercoquin et le plancton'
        w.save(update_fields=['title'])
        w.refresh_from_db()
        self.assertEqual(w.title_normalized, 'vercoquin et le plancton')

    def assert_refused(self, **fields):
        with self.subTest(**{k: str(v) for k, v in fields.items()}):
            with self.assertRaises(IntegrityError), transaction.atomic():
                Work.objects.create(**{'type': 'book', 'title': 'x', 'source': 'manual', **fields})

    def test_check_constraints(self):
        self.assert_refused(type='comic')
        self.assert_refused(title='')
        self.assert_refused(title='x' * 501)
        self.assert_refused(year=999)
        self.assert_refused(year=2101)
        self.assert_refused(original_language='French')
        self.assert_refused(synopsis='x' * 2001)
        self.assert_refused(source='wikipedia')


class DetailsModelTests(TestCase):
    def test_details_must_match_the_work_type(self):
        """The composite foreign key (work_id, work_type) refuses a film's details on a book."""
        book = work('book')
        with self.assertRaises(IntegrityError), transaction.atomic():
            FilmDetails.objects.create(work=book, tmdb_id=1)
        with self.assertRaises(IntegrityError), transaction.atomic():
            SeriesDetails.objects.create(work=book, tvmaze_id=1)
        # Even when the Django field is bypassed with raw SQL.
        with self.assertRaises(IntegrityError), transaction.atomic(), connection.cursor() as cursor:
            cursor.execute(
                "INSERT INTO catalog_film_details (work_id, work_type) VALUES (%s, 'book')", [book.pk],
            )
        BookDetails.objects.create(work=book)

    def test_external_identifiers_are_unique(self):
        BookDetails.objects.create(work=work('book', 'A'), isbn13='9782070612758')
        with self.assertRaises(IntegrityError), transaction.atomic():
            BookDetails.objects.create(work=work('book', 'B'), isbn13='9782070612758')
        FilmDetails.objects.create(work=work('film', 'A'), tmdb_id=438631, imdb_id='tt1160419')
        with self.assertRaises(IntegrityError), transaction.atomic():
            FilmDetails.objects.create(work=work('film', 'B'), tmdb_id=438631)
        with self.assertRaises(IntegrityError), transaction.atomic():
            FilmDetails.objects.create(work=work('film', 'C'), imdb_id='tt1160419')
        SeriesDetails.objects.create(work=work('series', 'A'), tvmaze_id=82)
        with self.assertRaises(IntegrityError), transaction.atomic():
            SeriesDetails.objects.create(work=work('series', 'B'), tvmaze_id=82)

    def test_several_books_without_isbn_are_allowed(self):
        BookDetails.objects.create(work=work('book', 'A'))
        BookDetails.objects.create(work=work('book', 'B'))
        self.assertEqual(BookDetails.objects.filter(isbn13__isnull=True).count(), 2)

    def test_details_check_constraints(self):
        cases = [
            (BookDetails, 'book', {'isbn13': '1234567890123'}),
            (BookDetails, 'book', {'isbn10': '12345'}),
            (BookDetails, 'book', {'page_count': 0}),
            (BookDetails, 'book', {'publisher': 'x' * 201}),
            (FilmDetails, 'film', {'imdb_id': '1160419'}),
            (FilmDetails, 'film', {'tmdb_id': 0}),
            (FilmDetails, 'film', {'runtime_minutes': -1}),
            (SeriesDetails, 'series', {'source_status': 'paused'}),
            (SeriesDetails, 'series', {'first_year': 2019, 'last_year': 2011}),
            (SeriesDetails, 'series', {'season_count': -1}),
        ]
        for model, type_, fields in cases:
            with self.subTest(model=model.__name__, **fields):
                w = work(type_)
                with self.assertRaises(IntegrityError), transaction.atomic():
                    model.objects.create(work=w, **fields)

    def test_deleting_a_work_deletes_its_details_and_artwork(self):
        w = work('film')
        FilmDetails.objects.create(work=w, tmdb_id=1)
        Artwork.objects.create(work=w, kind='poster')
        w.delete()
        self.assertFalse(FilmDetails.objects.exists())
        self.assertFalse(Artwork.objects.exists())


class ArtworkModelTests(TestCase):
    def test_ok_needs_an_image_and_a_thumbnail(self):
        with self.assertRaises(IntegrityError), transaction.atomic():
            Artwork.objects.create(work=work(), kind='cover', status='ok')

    def test_check_constraints(self):
        for fields in [{'kind': 'banner'}, {'kind': 'cover', 'status': 'lost'}, {'kind': 'cover', 'provider': 'x'},
                       {'kind': 'cover', 'content_sha256': 'abc'}, {'kind': 'cover', 'attempts': -1}]:
            with self.subTest(**fields):
                with self.assertRaises(IntegrityError), transaction.atomic():
                    Artwork.objects.create(work=work(), **fields)

    def test_an_uploaded_artwork_needs_its_uploader(self):
        with self.assertRaises(IntegrityError), transaction.atomic():
            Artwork.objects.create(work=work(), kind='cover', status='ok', provider='upload',
                                   image='artwork/a.webp', thumbnail='artwork/a-200.webp')


class LookupCacheModelTests(TestCase):
    def test_payload_must_be_an_object_or_an_array(self):
        LookupCache.objects.create(work_type='book', provider='openlibrary', query_key='a', payload={'docs': []})
        LookupCache.objects.create(work_type='book', provider='openlibrary', query_key='b', payload=[])
        with self.assertRaises(IntegrityError), transaction.atomic():
            LookupCache.objects.create(work_type='book', provider='openlibrary', query_key='c', payload='text')

    def test_one_entry_per_query(self):
        LookupCache.objects.create(work_type='book', provider='openlibrary', query_key='a', payload={})
        with self.assertRaises(IntegrityError), transaction.atomic():
            LookupCache.objects.create(work_type='book', provider='openlibrary', query_key='a', payload={})
