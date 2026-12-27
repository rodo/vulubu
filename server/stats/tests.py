import uuid
from datetime import date
from unittest import mock

from django.db import connection
from django.urls import reverse
from django.utils import timezone

from catalog.models import Artwork, Work
from entries.models import Entry
from vulubu.testing import VulubuTestCase, make_user

from . import services


class AdminStatsTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.staff = make_user('staff@example.org', is_staff=True)
        self.user = make_user('user@example.org')
        book = Work.objects.create(type='book', title='Dune', source='openlibrary')
        film = Work.objects.create(type='film', title='Alien', source='tmdb')
        Artwork.objects.create(work=book, kind='cover', status='ok', provider='openlibrary', image='a.webp',
                               thumbnail='a-t.webp')
        Artwork.objects.create(work=film, kind='poster', status='error')
        for work, visibility in [(book, 'public'), (book, 'private'), (film, 'followers')]:
            Entry.objects.create(id=uuid.uuid4(), user=self.user, work=work, work_type=work.type,
                                 status='finished', finished_on=date(2026, 1, 1), rating_objective=3, rating_personal=3,
                                 visibility=visibility)

    def test_staff_only(self):
        url = reverse('v1:admin-stats')
        self.assertEqual(self.client.get(url).status_code, 401)
        self.client.force_authenticate(self.user)
        self.assertEqual(self.client.get(url).status_code, 403)
        self.client.force_authenticate(self.staff)
        self.assertEqual(self.client.get(url, {'period': 'forever'}).status_code, 400)
        self.assertEqual(self.client.get(url, {'period': '7d'}).status_code, 200)

    def test_figures(self):
        data = services.compute('7d')
        self.assertEqual(data['users'], {'total': 2, 'new': 2, 'active': 0})
        self.assertEqual(data['entries']['total'], {'book': 2, 'film': 1, 'series': 0, 'video': 0, 'show': 0})
        self.assertEqual(data['entries']['by_visibility'], {'private': 1, 'followers': 1, 'public': 1})
        self.assertEqual(len(data['entries']['series']), 7)
        self.assertEqual(data['entries']['series'][-1], {'date': timezone.localdate().isoformat(), 'book': 2, 'film': 1,
                                                          'series': 0, 'video': 0, 'show': 0})
        self.assertEqual(data['works'], {'book': 1, 'film': 1, 'series': 0, 'video': 0, 'show': 0})
        self.assertEqual(data['artwork']['by_type']['film']['error'], 1)
        self.assertEqual(data['artwork']['by_source']['openlibrary']['success_rate'], 1.0)
        self.assertEqual(data['artwork']['by_source']['tmdb']['success_rate'], 0.0)
        self.assertEqual(data['artwork']['served_by'], {'openlibrary': 1})

    def test_a_year_is_counted_by_week(self):
        data = services.compute('365d')
        self.assertEqual(data['entries']['bucket'], 'week')
        self.assertIn(len(data['entries']['series']), (52, 53, 54))
        self.assertEqual(sum(row['book'] for row in data['entries']['series']), 2)

    def test_active_users_come_from_requests(self):
        self.client.force_authenticate(None)
        from rest_framework_simplejwt.tokens import AccessToken
        token = AccessToken.for_user(self.user)
        self.client.credentials(HTTP_AUTHORIZATION=f'Bearer {token}')
        self.assertEqual(self.client.get(reverse('v1:me')).status_code, 200)
        self.user.profile.refresh_from_db()
        self.assertIsNotNone(self.user.profile.last_seen_at)
        self.assertEqual(services.compute('7d')['users']['active'], 1)
        # At most one write an hour.
        seen = self.user.profile.last_seen_at
        self.client.get(reverse('v1:me'))
        self.user.profile.refresh_from_db()
        self.assertEqual(self.user.profile.last_seen_at, seen)

    def test_results_are_cached(self):
        first = services.stats('30d')
        Work.objects.create(type='series', title='Lost', source='manual')
        self.assertEqual(services.stats('30d'), first)
        self.assertEqual(services.compute('30d')['works']['series'], 1)


class AdminLot4Tests(VulubuTestCase):
    """ADM-3 (missing artwork), ADM-4 (top works), ADM-5 (queues)."""

    def setUp(self):
        super().setUp()
        self.staff = make_user('staff@example.org', is_staff=True)
        self.client.force_authenticate(self.staff)
        self.today = timezone.localdate()
        self.dune = Work.objects.create(type='book', title='Dune', source='openlibrary')
        self.ubik = Work.objects.create(type='book', title='Ubik', source='manual')
        self.alien = Work.objects.create(type='film', title='Alien', source='tmdb')
        Artwork.objects.create(work=self.dune, kind='cover', status='ok', provider='openlibrary', image='d.webp',
                               thumbnail='d-t.webp')
        Artwork.objects.create(work=self.ubik, kind='cover', status='none')
        Artwork.objects.create(work=self.alien, kind='poster', status='error', attempts=3, last_error='HTTP 500')

    def finished(self, user, work, rating, visibility='public', when=None):
        Entry.objects.create(id=uuid.uuid4(), user=user, work=work, work_type=work.type, status='finished',
                             finished_on=when or self.today, rating_objective=rating, visibility=visibility)

    def test_missing_artwork_list_and_filters(self):
        url = reverse('v1:admin-artwork')
        titles = lambda **q: [r['title'] for r in self.client.get(url, q).json()]  # noqa: E731
        self.assertEqual(sorted(titles()), ['Alien', 'Ubik'])
        self.assertEqual(titles(type='film'), ['Alien'])
        self.assertEqual(titles(status='none'), ['Ubik'])
        row = self.client.get(url, {'status': 'error'}).json()[0]
        self.assertEqual((row['attempts'], row['last_error'], row['source']), (3, 'HTTP 500', 'tmdb'))
        self.assertEqual(self.client.get(url, {'status': 'ok'}).status_code, 400)
        self.assertEqual(self.client.get(url, {'type': 'game'}).status_code, 400)

    def test_retry_resets_and_queues_the_fetch(self):
        url = reverse('v1:admin-artwork-retry', args=[self.alien.pk])
        with mock.patch('catalog.services.schedule_artwork') as schedule:
            self.assertEqual(self.client.post(url).status_code, 202)
        schedule.assert_called_once_with(self.alien.pk)
        artwork = Artwork.objects.get(pk=self.alien.pk)
        self.assertEqual((artwork.status, artwork.attempts, artwork.last_error), ('pending', 0, None))
        with mock.patch('catalog.services.schedule_artwork') as schedule:
            # Already found, or no artwork row: nothing to retry.
            self.assertEqual(self.client.post(reverse('v1:admin-artwork-retry', args=[self.dune.pk])).status_code,
                             404)
            self.assertEqual(self.client.post(reverse('v1:admin-artwork-retry', args=[uuid.uuid4()])).status_code,
                             404)
        schedule.assert_not_called()

    def test_artwork_routes_are_staff_only(self):
        for method, url in [('get', reverse('v1:admin-artwork')),
                            ('post', reverse('v1:admin-artwork-retry', args=[self.alien.pk]))]:
            self.client.force_authenticate(None)
            self.assertEqual(getattr(self.client, method)(url).status_code, 401)
            self.client.force_authenticate(make_user(f'{method}@example.org'))
            self.assertEqual(getattr(self.client, method)(url).status_code, 403)

    def test_top_works_count_everything_but_rate_on_shared_entries(self):
        a, b, c = (make_user(f'{n * 3}@example.org') for n in 'abc')
        for user in (a, b, c):
            self.finished(user, self.ubik, 2, visibility='private')
        self.finished(a, self.dune, 5)
        self.finished(b, self.dune, 4, visibility='followers')
        self.finished(c, self.alien, 5, when=self.today.replace(year=self.today.year - 2))  # out of the period
        top = services.compute('30d')['top_works']
        self.assertEqual([(r['title'], r['count']) for r in top['book']['most_finished']], [('Ubik', 3), ('Dune', 2)])
        self.assertEqual(top['book']['best_rated'], [
            {'work_id': str(self.dune.pk), 'title': 'Dune', 'count': 2, 'rating_objective_avg': 4.5},
        ])
        self.assertEqual(top['film'], {'most_finished': [], 'best_rated': []})

    def test_queues_count_waiting_running_and_failed_jobs(self):
        from procrastinate.contrib.django.models import ProcrastinateJob

        with connection.cursor() as cursor:
            for queue, state in [('artwork', 'todo'), ('artwork', 'todo'), ('artwork', 'failed'),
                                 ('default', 'doing'), ('default', 'succeeded')]:
                cursor.execute(
                    "INSERT INTO procrastinate_jobs (queue_name, task_name, args, status) "
                    "VALUES (%s, 'x', '{}', %s)", [queue, state],
                )
        self.assertEqual(ProcrastinateJob.objects.count(), 5)
        self.assertEqual(services.compute('7d')['queues'], {
            'artwork': {'todo': 2, 'doing': 0, 'failed': 1},
            'default': {'todo': 0, 'doing': 1, 'failed': 0},
        })
