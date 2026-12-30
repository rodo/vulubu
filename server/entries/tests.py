"""Entries: constraints, PUT/DELETE, sync feed, ownership, the three types."""
import uuid
from datetime import date, timedelta

from django.db import IntegrityError, connection, transaction
from django.test import TestCase
from django.urls import reverse
from django.utils import timezone

from catalog.models import SeriesDetails, Work
from vulubu.testing import VulubuTestCase, make_user

from .models import Entry, Tag
from .services import SYNC_OVERLAP

SYNC = reverse('v1:entry-list')


def entry_url(entry_id):
    return reverse('v1:entry-detail', args=[entry_id])


def make_work(work_type='book', title='Dune', seasons=None):
    work = Work.objects.create(type=work_type, title=title, source='manual')
    if work_type == 'series':
        SeriesDetails.objects.create(work=work, season_count=seasons)
    return work


def body(work, **extra):
    return {'work_id': str(work.pk), 'status': 'finished', 'finished_on': str(date.today()), 'rating_objective': 4,
            'rating_personal': 2, **extra}


class EntryConstraintTests(TestCase):
    def setUp(self):
        self.user = make_user()

    def create(self, work, **fields):
        values = {'work_type': work.type, 'status': 'finished', 'finished_on': date.today(), 'rating_objective': 3,
                  'rating_personal': 3, **fields}
        return Entry.objects.create(id=uuid.uuid4(), user=self.user, work=work, **values)

    def assert_refused(self, work, **fields):
        with self.subTest(type=work.type, **{k: str(v) for k, v in fields.items()}):
            with self.assertRaises(IntegrityError), transaction.atomic():
                self.create(work, **fields)

    def test_type_specific_fields_only_for_their_type(self):
        book, film, series = make_work('book'), make_work('film'), make_work('series')
        self.assert_refused(film, book_format='paper')
        self.assert_refused(series, book_format='audio')
        self.assert_refused(book, medium='tv')
        self.assert_refused(series, medium='cinema')
        self.assert_refused(book, language_version='vo')
        self.assert_refused(film, seasons_watched=[1])
        self.create(book, book_format='paper')
        self.create(film, medium='cinema', language_version='vost')
        self.create(series, medium='streaming', seasons_watched=[1, 2])

    def test_value_checks(self):
        book, series = make_work('book'), make_work('series')
        self.assert_refused(book, rating_objective=6)
        self.assert_refused(book, rating_personal=-1)
        self.assert_refused(book, status='paused')
        self.assert_refused(book, visibility='followers')
        self.assert_refused(book, review='x' * 5001)
        self.assert_refused(book, quote='x' * 501)
        self.assert_refused(series, seasons_watched=[0, 1])
        self.assert_refused(series, seasons_watched=list(range(1, 102)))

    def test_work_type_copy_cannot_diverge(self):
        """Composite foreign key (work_id, work_type): even raw SQL cannot lie about the type."""
        book = make_work('book')
        with self.assertRaises(IntegrityError), transaction.atomic():
            self.create(book, work_type='film')
        with self.assertRaises(IntegrityError), transaction.atomic(), connection.cursor() as cursor:
            cursor.execute(
                "INSERT INTO entries_entry (id, user_id, work_id, work_type, finished_on, rating_objective, "
                "rating_personal) VALUES (%s, %s, %s, 'series', now(), 1, 1)",
                [uuid.uuid4(), self.user.pk, book.pk],
            )

    def test_a_work_with_entries_cannot_be_deleted(self):
        book = make_work('book')
        self.create(book)
        with self.assertRaises(IntegrityError), transaction.atomic():
            book.delete()

    def test_tags_are_unique_per_user_whatever_the_case(self):
        Tag.objects.create(user=self.user, label='Polar')
        Tag.objects.create(user=make_user('other@example.org'), label='polar')
        with self.assertRaises(IntegrityError), transaction.atomic():
            Tag.objects.create(user=self.user, label='POLAR')


class EntryApiTestCase(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.user = make_user()
        self.client.force_authenticate(self.user)

    def put(self, entry_id, data, expected=None):
        response = self.client.put(entry_url(entry_id), data, format='json')
        if expected:
            self.assertEqual(response.status_code, expected, response.content)
        return response


class PutEntryTests(EntryApiTestCase):
    def test_create_one_entry_of_each_type(self):
        cases = [
            (make_work('book'), {'book_format': 'audio'}),
            (make_work('film'), {'medium': 'cinema', 'language_version': 'vost'}),
            (make_work('series', seasons=8), {'medium': 'streaming', 'seasons_watched': [3, 1, 2, 2]}),
        ]
        for work, extra in cases:
            with self.subTest(type=work.type):
                data = self.put(uuid.uuid4(), body(work, **extra), expected=201).json()
                self.assertEqual(data['work_type'], work.type)
                self.assertEqual(data['work']['id'], str(work.pk))
                self.assertEqual(data['status'], 'finished')
                self.assertEqual(data['visibility'], 'private')  # profile default
                for key, value in extra.items():
                    expected = sorted(set(value)) if key == 'seasons_watched' else value
                    self.assertEqual(data[key], expected)

    def test_put_is_idempotent_and_replaces(self):
        work, entry_id = make_work(), uuid.uuid4()
        first = self.put(entry_id, body(work, review='Bien.', tags=['polar']), expected=201).json()
        again = self.put(entry_id, body(work, review='Bien.', tags=['polar']), expected=200).json()
        self.assertEqual(first['created_at'], again['created_at'])
        self.assertGreaterEqual(again['updated_at'], first['updated_at'])
        replaced = self.put(entry_id, body(work, rating_personal=5), expected=200).json()
        self.assertEqual((replaced['review'], replaced['tags'], replaced['rating_personal']), ('', [], 5))
        self.assertEqual(Entry.objects.count(), 1)

    def test_visibility_defaults_to_the_profile_then_is_kept(self):
        self.user.profile.default_visibility = 'friends'
        self.user.profile.save()
        work, entry_id = make_work(), uuid.uuid4()
        self.assertEqual(self.put(entry_id, body(work), expected=201).json()['visibility'], 'friends')
        self.put(entry_id, body(work, visibility='public'), expected=200)
        self.assertEqual(self.put(entry_id, body(work), expected=200).json()['visibility'], 'public')

    def test_type_specific_fields_are_refused_for_other_types(self):
        book, film, series = make_work('book'), make_work('film'), make_work('series')
        cases = [(book, {'medium': 'tv'}), (book, {'seasons_watched': [1]}), (film, {'book_format': 'paper'}),
                 (series, {'medium': 'cinema'}), (book, {'language_version': 'vo'}), (film, {'seasons_watched': [1]})]
        for work, extra in cases:
            with self.subTest(type=work.type, **extra):
                response = self.put(uuid.uuid4(), body(work, **extra), expected=400)
                self.assertIn(next(iter(extra)), response.json()['errors'])
        self.assertFalse(Entry.objects.exists())

    def test_seasons_watched_are_bounded_by_the_known_season_count(self):
        series = make_work('series', seasons=3)
        response = self.put(uuid.uuid4(), body(series, seasons_watched=[1, 4]), expected=400)
        self.assertIn('seasons_watched', response.json()['errors'])
        unknown = make_work('series', 'Inconnue')
        self.put(uuid.uuid4(), body(unknown, seasons_watched=[12]), expected=201)
        empty = self.put(uuid.uuid4(), body(series, seasons_watched=[]), expected=201).json()
        self.assertIsNone(empty['seasons_watched'])  # empty = the whole series

    def test_invalid_values(self):
        work = make_work()
        tomorrow2 = timezone.localdate() + timedelta(days=2)
        cases = [{'rating_objective': 6}, {'rating_personal': -1}, {'finished_on': str(tomorrow2)},
                 {'status': 'planned'},  # still to watch, with an end date
                 {'status': 'paused'}, {'visibility': 'everyone'}, {'review': 'x' * 5001},
                 {'work_id': str(uuid.uuid4())}, {'unknown_field': 1}, {'tags': ['x' * 51]}]
        for extra in cases:
            with self.subTest(**{k: str(v)[:20] for k, v in extra.items()}):
                self.put(uuid.uuid4(), body(work, **extra), expected=400)

    def test_followers_is_read_as_friends(self):
        """Decision 34: the Android app up to 0.7.30 still sends the old name."""
        entry_id = uuid.uuid4()
        data = self.put(entry_id, body(make_work(), visibility='followers'), expected=201).json()
        self.assertEqual(data['visibility'], 'friends')
        self.assertEqual(Entry.objects.get(pk=entry_id).visibility, 'friends')

    def test_tags_are_created_once_and_reused(self):
        work = make_work()
        data = self.put(uuid.uuid4(), body(work, tags=['Polar', ' polar ', 'au  ciné']), expected=201).json()
        self.assertEqual(data['tags'], ['au ciné', 'Polar'])
        self.put(uuid.uuid4(), body(work, tags=['POLAR']), expected=201)
        self.assertEqual(Tag.objects.filter(user=self.user).count(), 2)

    def test_someone_elses_entry_cannot_be_read_written_or_deleted(self):
        work, entry_id = make_work(), uuid.uuid4()
        self.put(entry_id, body(work, visibility='public'), expected=201)
        self.client.force_authenticate(make_user('other@example.org'))
        self.assertEqual(self.client.get(entry_url(entry_id)).status_code, 404)
        self.put(entry_id, body(work, review='piraté'), expected=404)
        self.assertEqual(self.client.delete(entry_url(entry_id)).status_code, 404)
        self.assertEqual(self.client.get(SYNC).json()['results'], [])
        self.assertEqual(Entry.objects.get(pk=entry_id).review, '')

    def test_anonymous_is_refused(self):
        self.client.force_authenticate(None)
        self.assertEqual(self.client.get(SYNC).status_code, 401)
        self.assertEqual(self.put(uuid.uuid4(), {}).status_code, 401)


class DeleteAndSyncTests(EntryApiTestCase):
    def test_delete_is_soft_and_idempotent_and_put_restores(self):
        work, entry_id = make_work(), uuid.uuid4()
        self.put(entry_id, body(work), expected=201)
        self.assertEqual(self.client.delete(entry_url(entry_id)).status_code, 204)
        self.assertEqual(self.client.delete(entry_url(entry_id)).status_code, 204)
        entry = Entry.objects.get(pk=entry_id)
        self.assertIsNotNone(entry.deleted_at)
        self.assertTrue(self.client.get(entry_url(entry_id)).json()['deleted'])
        self.assertEqual(self.client.delete(entry_url(uuid.uuid4())).status_code, 404)
        # A later write from another device wins over the deletion.
        self.assertFalse(self.put(entry_id, body(work), expected=200).json()['deleted'])

    def test_full_sync_then_incremental_sync_with_deletions(self):
        work = make_work()
        ids = [uuid.uuid4() for _ in range(3)]
        for entry_id in ids:
            self.put(entry_id, body(work), expected=201)
        first = self.client.get(SYNC).json()
        self.assertEqual(sorted(e['id'] for e in first['results']), sorted(str(i) for i in ids))
        self.assertIsNone(first['next'])

        # As if the previous sync had happened a while ago: rows well before the
        # cursor, cursor itself more than the overlap before the new writes.
        Entry.objects.update(updated_at=timezone.now() - SYNC_OVERLAP * 10)
        cursor = (timezone.now() - SYNC_OVERLAP * 5).isoformat()
        self.client.delete(entry_url(ids[0]))
        self.put(ids[1], body(work, rating_objective=1), expected=200)
        changed = self.client.get(SYNC, {'since': cursor}).json()
        self.assertEqual({e['id']: e['deleted'] for e in changed['results']}, {str(ids[0]): True, str(ids[1]): False})
        self.assertNotEqual(changed['cursor'], cursor)

    def test_sync_overlap_returns_recent_rows_again(self):
        work, entry_id = make_work(), uuid.uuid4()
        self.put(entry_id, body(work), expected=201)
        cursor = self.client.get(SYNC).json()['cursor']
        again = self.client.get(SYNC, {'since': cursor}).json()
        self.assertEqual([e['id'] for e in again['results']], [str(entry_id)])  # merged idempotently by the app

    def test_sync_pages(self):
        from . import services
        work = make_work()
        for _ in range(5):
            self.put(uuid.uuid4(), body(work), expected=201)
        original = services.SYNC_PAGE_SIZE
        self.addCleanup(setattr, services, 'SYNC_PAGE_SIZE', original)
        services.SYNC_PAGE_SIZE = 2
        seen, params = [], {}
        for _ in range(10):
            page = self.client.get(SYNC, params).json()
            seen += [e['id'] for e in page['results']]
            if not page['next']:
                break
            params = {'after': page['next']}
        self.assertEqual(len(seen), 5)
        self.assertEqual(len(set(seen)), 5)

    def test_invalid_cursors(self):
        for params in [{'since': 'yesterday'}, {'since': '2026-01-01T00:00:00'}, {'after': 'garbage'}]:
            with self.subTest(**params):
                self.assertEqual(self.client.get(SYNC, params).status_code, 400)


class WorkStatsTests(EntryApiTestCase):
    def test_averages_count_only_shared_entries(self):
        work = make_work('film')
        self.put(uuid.uuid4(), body(work, rating_objective=5, rating_personal=1, visibility='public'), expected=201)
        self.put(uuid.uuid4(), body(work, rating_objective=3, rating_personal=4, visibility='friends'),
                 expected=201)
        self.put(uuid.uuid4(), body(work, rating_objective=0, rating_personal=0, visibility='private'), expected=201)
        deleted = uuid.uuid4()
        self.put(deleted, body(work, rating_objective=0, rating_personal=0, visibility='public'), expected=201)
        self.client.delete(entry_url(deleted))
        stats = self.client.get(reverse('v1:work-detail', args=[work.pk])).json()['stats']
        self.assertEqual(stats, {'entry_count': 2, 'rating_objective_avg': 4.0, 'rating_personal_avg': 2.5})

    def test_no_entries(self):
        stats = self.client.get(reverse('v1:work-detail', args=[make_work().pk])).json()['stats']
        self.assertEqual(stats, {'entry_count': 0, 'rating_objective_avg': None, 'rating_personal_avg': None})


class SyncQueryCountTests(EntryApiTestCase):
    def test_the_number_of_queries_does_not_grow_with_the_entries(self):
        works = [make_work('book'), make_work('film'), make_work('series', seasons=2)]

        def sync_queries():
            from django.db import connection
            from django.test.utils import CaptureQueriesContext
            with CaptureQueriesContext(connection) as ctx:
                self.assertEqual(self.client.get(SYNC).status_code, 200)
            return len(ctx.captured_queries)

        for work in works:
            self.put(uuid.uuid4(), body(work, tags=['a']), expected=201)
        few = sync_queries()
        for work in works * 5:
            self.put(uuid.uuid4(), body(work, tags=['a', 'b']), expected=201)
        self.assertEqual(sync_queries(), few)


class PlannedAndOptionalTests(EntryApiTestCase):
    """Decisions 15 to 17: optional ratings and end date, "to read / to watch" by default."""

    def test_only_the_work_is_needed_and_the_entry_is_to_watch(self):
        film = make_work('film')
        data = self.put(uuid.uuid4(), {'work_id': str(film.pk)}, expected=201).json()
        self.assertEqual(data['status'], 'planned')
        self.assertIsNone(data['finished_on'])
        self.assertIsNone(data['rating_objective'])
        self.assertIsNone(data['rating_personal'])

    def test_seen_without_a_date_nor_ratings(self):
        series = make_work('series')
        data = self.put(uuid.uuid4(), {'work_id': str(series.pk), 'status': 'finished', 'finished_on': None,
                                       'rating_objective': None, 'rating_personal': 3}, expected=201).json()
        self.assertEqual((data['status'], data['finished_on'], data['rating_objective']), ('finished', None, None))

    def test_to_watch_with_a_date_is_refused(self):
        response = self.put(uuid.uuid4(), {'work_id': str(make_work('film').pk), 'finished_on': str(date.today())},
                            expected=400)
        self.assertIn('finished_on', response.json()['errors'])

    def test_the_database_refuses_it_too(self):
        work = make_work('film')
        with self.assertRaises(IntegrityError), transaction.atomic():
            Entry.objects.create(id=uuid.uuid4(), user=self.user, work=work, work_type='film', status='planned',
                                 finished_on=date.today())

    def test_averages_skip_entries_not_rated(self):
        work = make_work('film')
        other = make_user('other@example.org', pseudo='other')
        for user, rating in [(self.user, 4), (other, None)]:
            Entry.objects.create(id=uuid.uuid4(), user=user, work=work, work_type='film', status='finished',
                                 rating_objective=rating, visibility='public')
        stats = self.client.get(reverse('v1:work-detail', args=[work.pk])).json()['stats']
        self.assertEqual((stats['entry_count'], stats['rating_objective_avg'], stats['rating_personal_avg']),
                         (2, 4.0, None))

    def test_the_export_keeps_entries_without_date(self):
        Entry.objects.create(id=uuid.uuid4(), user=self.user, work=make_work('film'), work_type='film')
        entry = self.client.get(reverse('v1:me-export')).json()['entries'][0]
        self.assertEqual((entry['status'], entry['finished_on'], entry['rating_objective']), ('planned', None, None))


class TopRankTests(EntryApiTestCase):
    """CLA-3: my order between works of equal rating, kept by the server for my other devices."""

    def test_saved_synced_and_bounded(self):
        entry_id = uuid.uuid4()
        data = self.put(entry_id, body(make_work(), top_rank=2), expected=201).json()
        self.assertEqual(data['top_rank'], 2)
        self.assertIsNone(self.put(uuid.uuid4(), body(make_work('film')), expected=201).json()['top_rank'])
        self.put(uuid.uuid4(), body(make_work(), top_rank=-1), expected=400)
        with self.assertRaises(IntegrityError), transaction.atomic():
            Entry.objects.filter(pk=entry_id).update(top_rank=-1)

    def test_others_never_see_it(self):
        from social.serializers import SharedEntrySerializer

        self.assertNotIn('top_rank', SharedEntrySerializer.Meta.fields)
