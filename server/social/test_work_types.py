"""Issue #146: the kinds of works each user shows in their vulubu.

The author's choice hides their entries of a type they turned off everywhere they appear; the
reader's choice filters their own lists (feed, someone's page, recommendations). Nothing is
deleted: turning a type back on brings everything back.
"""
from django.db import IntegrityError, transaction
from django.urls import reverse

from accounts.models import Profile

from .models import Follow, Recommendation
from .tests import SocialTestCase, befriend, make_entry, make_work

ME = reverse('v1:me')
FEED = reverse('v1:feed')
INBOX = reverse('v1:recommendations')
INBOX_COUNT = reverse('v1:recommendations-count')
ALL_TYPES = 'book,film,series,video,show'


def choose(user, *types):
    profile = user.profile  # the instance the authenticated test client reads
    profile.work_types = list(types) if types else None
    profile.save(update_fields=['work_types'])


class WorkTypesSettingTests(SocialTestCase):
    def test_null_until_chosen_then_at_least_one_type_in_catalog_order(self):
        self.assertIsNone(self.client.get(ME).json()['work_types'])

        response = self.client.patch(ME, {'work_types': ['film', 'book', 'film']}, format='json')
        self.assertEqual(response.status_code, 200, response.content)
        self.assertEqual(response.json()['work_types'], ['book', 'film'])

        for wrong in ([], None, ['comic']):
            response = self.client.patch(ME, {'work_types': wrong}, format='json')
            self.assertEqual(response.status_code, 400, wrong)
        self.assertEqual(self.client.get(ME).json()['work_types'], ['book', 'film'])

    def test_the_database_refuses_an_empty_or_unknown_choice(self):
        for wrong in ([], ['comic']):
            with self.assertRaises(IntegrityError), transaction.atomic():
                Profile.objects.filter(user=self.me).update(work_types=wrong)


class AdminFormTests(SocialTestCase):
    def test_an_empty_field_keeps_not_chosen_and_the_profile_saves(self):
        from accounts.admin import ProfileForm

        profile = self.me.profile
        data = {'pseudo': profile.pseudo, 'bio': 'New bio', 'default_visibility': profile.default_visibility,
                'language': profile.language, 'work_types': ''}
        form = ProfileForm(data=data, instance=profile)
        self.assertTrue(form.is_valid(), form.errors)
        form.save()
        profile.refresh_from_db()
        self.assertEqual((profile.bio, profile.work_types), ('New bio', None))
        form = ProfileForm(data={**data, 'work_types': 'book,film'}, instance=profile)
        self.assertTrue(form.is_valid(), form.errors)
        self.assertEqual(form.save().work_types, ['book', 'film'])


class AuthorChoiceTests(SocialTestCase):
    """Alice turned films off: her films are hidden wherever she appears, never deleted."""

    def setUp(self):
        super().setUp()
        Follow.objects.create(follower=self.me, followed=self.alice)
        self.book = make_entry(self.alice, self.work)
        self.alien = make_entry(self.alice, self.film)
        choose(self.alice, 'book', 'series')

    def test_hidden_on_her_page_her_counts_the_feed_and_the_work(self):
        self.assertEqual(self.ids(self.client.get(reverse('v1:user-entries', args=['alice']))), {str(self.book.id)})
        counts = self.client.get(reverse('v1:user-detail', args=['alice'])).json()['entry_counts']
        self.assertEqual((counts['book'], counts['film']), (1, 0))
        self.assertEqual(self.ids(self.client.get(FEED)), {str(self.book.id)})
        self.assertEqual(self.ids(self.client.get(reverse('v1:work-entries', args=[self.film.id]))), set())
        response = self.client.get(reverse('v1:shared-entry', args=[self.alien.id]))
        self.assertEqual(response.status_code, 404)

    def test_turned_back_on_everything_is_back(self):
        choose(self.alice, 'book', 'film')
        self.assertEqual(self.ids(self.client.get(FEED)), {str(self.book.id), str(self.alien.id)})


class ReaderChoiceTests(SocialTestCase):
    """I turned films off: my own lists leave films out; a link to a film still opens."""

    def setUp(self):
        super().setUp()
        Follow.objects.create(follower=self.me, followed=self.alice)
        befriend(self.me, self.alice)
        self.book = make_entry(self.alice, self.work)
        self.alien = make_entry(self.alice, self.film)
        self.client.credentials(HTTP_X_VULUBU_TYPES=ALL_TYPES)
        choose(self.me, 'book')

    def test_my_feed_and_their_page_show_my_kinds_only(self):
        self.assertEqual(self.ids(self.client.get(FEED)), {str(self.book.id)})
        self.assertEqual(self.ids(self.client.get(reverse('v1:user-entries', args=['alice']))), {str(self.book.id)})
        counts = self.client.get(reverse('v1:user-detail', args=['alice'])).json()['entry_counts']
        self.assertEqual(counts, {'book': 1, 'film': 0, 'series': 0, 'video': 0})

    def test_a_link_to_a_work_or_an_entry_still_opens(self):
        self.assertEqual(self.ids(self.client.get(reverse('v1:work-entries', args=[self.film.id]))),
                         {str(self.alien.id)})
        response = self.client.get(reverse('v1:shared-entry', args=[self.alien.id]))
        self.assertEqual(response.status_code, 200)

    def test_recommendations_of_a_hidden_kind_wait_hidden(self):
        Recommendation.objects.create(sender=self.alice, recipient=self.me, work=self.work)
        Recommendation.objects.create(sender=self.alice, recipient=self.me, work=make_work('film', 'Brazil'))
        self.assertEqual(len(self.client.get(INBOX).json()), 1)
        self.assertEqual(self.client.get(INBOX_COUNT).json(), {'pending': 1})
        choose(self.me, 'book', 'film')
        self.assertEqual(self.client.get(INBOX_COUNT).json(), {'pending': 2})

    def test_an_app_that_knows_none_of_my_kinds_shows_all_it_knows(self):
        # Only shows, chosen on Android, read from the web app: like the app, every type it knows.
        choose(self.me, 'show')
        self.client.credentials(HTTP_X_VULUBU_TYPES='book,film,series,video')
        self.assertEqual(self.ids(self.client.get(FEED)), {str(self.book.id), str(self.alien.id)})
        self.assertEqual(self.client.get(INBOX_COUNT).json(), {'pending': 0})

    def test_my_sync_still_returns_every_entry(self):
        make_entry(self.me, self.film, visibility='private')
        response = self.client.get(reverse('v1:entry-list'))
        self.assertEqual([e['work_type'] for e in response.json()['results']], ['film'])
