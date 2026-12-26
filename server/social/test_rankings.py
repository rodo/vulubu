"""Community rankings (SOC-5): per type, shared finished entries only, a minimum per work."""
from datetime import timedelta

from django.core.cache import cache
from django.test import override_settings
from django.urls import reverse
from django.utils import timezone

from vulubu.testing import make_user

from .tests import SocialTestCase, make_entry, make_work


class RankingsTests(SocialTestCase):
    def setUp(self):
        super().setUp()
        cache.clear()
        self.carol = make_user('carol@example.org', pseudo='carol')
        self.today = timezone.localdate()

    def get(self, expected=200, **params):
        response = self.client.get(reverse('v1:rankings'), params)
        self.assertEqual(response.status_code, expected, response.content)
        return response.json()

    def titles(self, **params):
        return [row['work']['title'] for row in self.get(**params)]

    def finished(self, user, work, objective, personal, days_ago=1, visibility='public', **extra):
        return make_entry(user, work, visibility, rating_objective=objective, rating_personal=personal,
                          finished_on=self.today - timedelta(days=days_ago), **extra)

    def test_type_is_required_and_values_are_checked(self):
        self.assertIn('type', self.get(400)['errors'])
        self.assertIn('type', self.get(400, type='game')['errors'])
        self.assertIn('period', self.get(400, type='book', period='week')['errors'])
        self.assertIn('by', self.get(400, type='book', by='fun')['errors'])

    def test_anonymous_is_refused(self):
        self.client.force_authenticate(None)
        self.assertEqual(self.client.get(reverse('v1:rankings'), {'type': 'book'}).status_code, 401)

    def test_best_rated_with_at_least_two_shared_entries(self):
        dune, solaris, lone = self.work, make_work('book', 'Solaris'), make_work('book', 'Seul')
        self.finished(self.alice, dune, 4, 5)
        self.finished(self.bob, dune, 5, 2, visibility='followers')
        self.finished(self.alice, solaris, 5, 4)
        self.finished(self.bob, solaris, 5, 4)
        self.finished(self.carol, lone, 5, 5)  # one entry: under the threshold
        rows = self.get(type='book')
        self.assertEqual([r['work']['title'] for r in rows], ['Solaris', 'Dune'])
        self.assertEqual((rows[1]['count'], rows[1]['rating_objective_avg'], rows[1]['rating_personal_avg']),
                         (2, 4.5, 3.5))
        self.assertEqual(self.titles(type='book', by='personal'), ['Solaris', 'Dune'])

    def test_private_planned_undated_and_suspended_entries_do_not_count(self):
        self.finished(self.alice, self.work, 5, 5)
        self.finished(self.bob, self.work, 5, 5, visibility='private')
        make_entry(self.carol, self.work, status='planned', finished_on=None)
        make_entry(self.carol, self.work, finished_on=None)  # finished, no date
        self.assertEqual(self.titles(type='book'), [])
        self.finished(self.carol, self.work, 3, 3)
        cache.clear()
        self.assertEqual(self.titles(type='book'), ['Dune'])
        self.carol.is_active = False
        self.carol.save()
        cache.clear()
        self.assertEqual(self.titles(type='book'), [])

    def test_types_are_never_mixed(self):
        for user in (self.alice, self.bob):
            self.finished(user, self.work, 4, 4)
            self.finished(user, self.film, 5, 5)
        self.assertEqual(self.titles(type='book'), ['Dune'])
        self.assertEqual(self.titles(type='film'), ['Alien'])
        self.assertEqual(self.titles(type='series'), [])

    def test_the_period_is_a_rolling_window_on_the_end_date(self):
        old = make_work('book', 'Ancien')
        for user in (self.alice, self.bob):
            self.finished(user, self.work, 3, 3, days_ago=10)
            self.finished(user, old, 5, 5, days_ago=200)
        self.assertEqual(self.titles(type='book', period='month'), ['Dune'])
        self.assertEqual(self.titles(type='book', period='year'), ['Ancien', 'Dune'])
        self.assertEqual(self.titles(type='book'), ['Ancien', 'Dune'])  # year by default
        self.finished(self.carol, old, 5, 5, days_ago=400)
        self.assertEqual(self.get(type='book', period='all')[0]['count'], 3)

    def test_most_read_and_unrated_entries(self):
        popular = make_work('book', 'Populaire')
        for user in (self.alice, self.bob, self.carol):
            self.finished(user, popular, None, None)
        self.finished(self.alice, self.work, None, 4)
        self.finished(self.bob, self.work, 2, None)
        self.assertEqual(self.titles(type='book', by='count'), ['Populaire', 'Dune'])
        # Nobody rated "Populaire": no place in the rating rankings. Not rated is not 0.
        self.assertEqual(self.titles(type='book', by='objective'), ['Dune'])
        dune = self.get(type='book', by='objective')[0]
        self.assertEqual((dune['rating_objective_avg'], dune['rating_personal_avg']), (2.0, 4.0))

    @override_settings(RANKINGS_MIN_ENTRIES=3)
    def test_the_threshold_is_a_setting(self):
        for user in (self.alice, self.bob):
            self.finished(user, self.work, 4, 4)
        self.assertEqual(self.titles(type='book'), [])

    def test_results_are_cached(self):
        for user in (self.alice, self.bob):
            self.finished(user, self.work, 4, 4)
        self.assertEqual(self.titles(type='book'), ['Dune'])
        with self.assertNumQueries(1):  # only the works of the cached rows
            self.get(type='book')
