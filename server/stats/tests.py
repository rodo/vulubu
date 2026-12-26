import uuid
from datetime import date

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
        self.assertEqual(data['entries']['total'], {'book': 2, 'film': 1, 'series': 0})
        self.assertEqual(data['entries']['by_visibility'], {'private': 1, 'followers': 1, 'public': 1})
        self.assertEqual(len(data['entries']['series']), 7)
        self.assertEqual(data['entries']['series'][-1], {'date': timezone.localdate().isoformat(), 'book': 2, 'film': 1,
                                                          'series': 0})
        self.assertEqual(data['works'], {'book': 1, 'film': 1, 'series': 0})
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
