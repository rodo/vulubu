"""Follow, feed, user and work pages: the visibility rule above all."""
import uuid
from datetime import date

from django.db import IntegrityError, transaction
from django.test import TestCase
from django.urls import reverse

from catalog.models import Work
from entries.models import Entry
from vulubu.testing import VulubuTestCase, make_user

from .models import Block, Follow, FriendRequest, Friendship


def befriend(one, other):
    return Friendship.objects.create(**Friendship.pair(one, other))


def make_work(work_type='book', title='Dune'):
    return Work.objects.create(type=work_type, title=title, source='manual')


def make_entry(user, work, visibility='public', **extra):
    values = {'finished_on': date(2026, 1, 1), 'status': 'finished', 'rating_objective': 4, 'rating_personal': 3,
              'visibility': visibility, **extra}
    return Entry.objects.create(id=uuid.uuid4(), user=user, work=work, work_type=work.type, **values)


class FollowConstraintTests(TestCase):
    def test_unique_and_not_self(self):
        a, b = make_user('aaa@example.org'), make_user('bbb@example.org')
        Follow.objects.create(follower=a, followed=b)
        with self.assertRaises(IntegrityError), transaction.atomic():
            Follow.objects.create(follower=a, followed=b)
        with self.assertRaises(IntegrityError), transaction.atomic():
            Follow.objects.create(follower=a, followed=a)


class SocialTestCase(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.me = make_user('me@example.org', pseudo='Moi')
        self.alice = make_user('alice@example.org', pseudo='Alice')
        self.bob = make_user('bob@example.org', pseudo='bob')
        self.client.force_authenticate(self.me)
        self.work = make_work()
        self.film = make_work('film', 'Alien')

    def ids(self, response):
        self.assertEqual(response.status_code, 200, response.content)
        return {e['id'] for e in response.json()['results']}


class FollowTests(SocialTestCase):
    def url(self, pseudo):
        return reverse('v1:user-follow', args=[pseudo])

    def test_follow_is_idempotent_and_case_insensitive(self):
        self.assertEqual(self.client.post(self.url('alice')).status_code, 201)
        self.assertEqual(self.client.post(self.url('ALICE')).status_code, 200)
        self.assertEqual(Follow.objects.filter(follower=self.me).count(), 1)
        self.assertEqual(self.client.delete(self.url('Alice')).status_code, 204)
        self.assertEqual(self.client.delete(self.url('Alice')).status_code, 204)
        self.assertFalse(Follow.objects.exists())

    def test_cannot_follow_oneself_or_nobody(self):
        response = self.client.post(self.url('moi'))
        self.assertEqual((response.status_code, response.json()['code']), (400, 'follow_self'))
        self.assertEqual(self.client.post(self.url('nobody')).status_code, 404)
        inactive = make_user('gone@example.org', pseudo='gone', is_active=False)
        self.assertEqual(self.client.post(self.url(inactive.profile.pseudo)).status_code, 404)

    def test_my_following_and_followers(self):
        Follow.objects.create(follower=self.me, followed=self.alice)
        Follow.objects.create(follower=self.bob, followed=self.me)
        following = self.client.get(reverse('v1:me-following')).json()
        self.assertEqual([(u['pseudo'], u['is_following']) for u in following], [('Alice', True)])
        followers = self.client.get(reverse('v1:me-followers')).json()
        self.assertEqual([(u['pseudo'], u['is_following']) for u in followers], [('bob', False)])

    def test_search_by_start_of_pseudo(self):
        make_user('alix@example.org', pseudo='alix')
        Follow.objects.create(follower=self.me, followed=self.alice)
        found = self.client.get(reverse('v1:user-search'), {'q': 'al'}).json()
        self.assertEqual([(u['pseudo'], u['is_following']) for u in found], [('Alice', True), ('alix', False)])
        self.assertEqual(self.client.get(reverse('v1:user-search'), {'q': 'm'}).status_code, 400)
        self.assertEqual(self.client.get(reverse('v1:user-search'), {'q': 'mo'}).json(), [])  # not myself


class VisibilityTests(SocialTestCase):
    """The rule of specifications.md § 3.7, on every route that shows others' entries."""

    def setUp(self):
        super().setUp()
        self.public = make_entry(self.alice, self.work, 'public')
        self.friends = make_entry(self.alice, self.work, 'friends')
        self.private = make_entry(self.alice, self.work, 'private')
        self.deleted = make_entry(self.alice, self.work, 'public')
        Entry.objects.filter(pk=self.deleted.pk).update(deleted_at='2026-02-01T00:00:00Z')
        self.mine = make_entry(self.me, self.work, 'private')

    def test_user_page_friends_entries_for_friends_only(self):
        url = reverse('v1:user-entries', args=['alice'])
        self.assertEqual(self.ids(self.client.get(url)), {str(self.public.pk)})
        # Decision 34: following someone is not enough, nor is a pending or declined request.
        Follow.objects.create(follower=self.me, followed=self.alice)
        FriendRequest.objects.create(sender=self.me, recipient=self.alice)
        self.assertEqual(self.ids(self.client.get(url)), {str(self.public.pk)})
        FriendRequest.objects.update(status='declined', answered_at='2026-02-01T00:00:00Z')
        self.assertEqual(self.ids(self.client.get(url)), {str(self.public.pk)})
        befriend(self.me, self.alice)
        self.assertEqual(self.ids(self.client.get(url)), {str(self.public.pk), str(self.friends.pk)})

    def test_work_page_shows_visible_reviews_and_mine(self):
        url = reverse('v1:work-entries', args=[self.work.pk])
        self.assertEqual(self.ids(self.client.get(url)), {str(self.public.pk), str(self.mine.pk)})
        befriend(self.alice, self.me)
        self.assertEqual(self.ids(self.client.get(url)), {str(self.public.pk), str(self.friends.pk), str(self.mine.pk)})
        self.assertEqual(self.client.get(reverse('v1:work-entries', args=[uuid.uuid4()])).status_code, 404)

    def test_feed_only_people_i_follow(self):
        make_entry(self.bob, self.work, 'public')  # not followed
        self.assertEqual(self.ids(self.client.get(reverse('v1:feed'))), set())
        Follow.objects.create(follower=self.me, followed=self.alice)
        self.assertEqual(self.ids(self.client.get(reverse('v1:feed'))), {str(self.public.pk)})
        befriend(self.me, self.alice)
        self.assertEqual(self.ids(self.client.get(reverse('v1:feed'))), {str(self.public.pk), str(self.friends.pk)})

    def test_suspended_accounts_disappear(self):
        Follow.objects.create(follower=self.me, followed=self.alice)
        self.alice.is_active = False
        self.alice.save()
        self.assertEqual(self.ids(self.client.get(reverse('v1:feed'))), set())
        self.assertEqual(self.client.get(reverse('v1:user-detail', args=['alice'])).status_code, 404)

    def test_shared_entries_hide_tags_and_show_the_author(self):
        entry = self.client.get(reverse('v1:user-entries', args=['alice'])).json()['results'][0]
        self.assertEqual(entry['author'], {'pseudo': 'Alice', 'avatar_url': None})
        self.assertNotIn('tags', entry)
        self.assertEqual(entry['work']['title'], 'Dune')

    def test_profile_counts_follow_the_rule(self):
        make_entry(self.alice, self.film, 'public')
        Follow.objects.create(follower=self.bob, followed=self.alice)
        profile = self.client.get(reverse('v1:user-detail', args=['ALICE'])).json()
        self.assertEqual(profile['entry_counts'], {'book': 1, 'film': 1, 'series': 0})
        self.assertEqual((profile['followers_count'], profile['following_count']), (1, 0))
        self.assertEqual((profile['is_following'], profile['is_me']), (False, False))
        Follow.objects.create(follower=self.me, followed=self.alice)
        profile = self.client.get(reverse('v1:user-detail', args=['alice'])).json()
        self.assertEqual(profile['entry_counts']['book'], 1)
        self.assertTrue(profile['is_following'])
        befriend(self.me, self.alice)
        profile = self.client.get(reverse('v1:user-detail', args=['alice'])).json()
        self.assertEqual(profile['entry_counts']['book'], 2)
        self.assertEqual((profile['friends_count'], profile['is_friend'], profile['friend_request']), (1, True, 'none'))
        me = self.client.get(reverse('v1:user-detail', args=['moi'])).json()
        self.assertTrue(me['is_me'])
        self.assertEqual(me['entry_counts']['book'], 1)  # my private entry, seen by me

    def test_one_shared_entry_follows_the_rule(self):
        def status(entry_id):
            return self.client.get(reverse('v1:shared-entry', args=[entry_id])).status_code

        response = self.client.get(reverse('v1:shared-entry', args=[self.public.pk]))
        self.assertEqual(response.status_code, 200, response.content)
        entry = response.json()
        self.assertEqual((entry['id'], entry['author']['pseudo']), (str(self.public.pk), 'Alice'))
        self.assertNotIn('review', entry)
        self.assertNotIn('tags', entry)
        # Hidden or missing entries are all the same 404: nothing tells them apart.
        for hidden in [self.friends.pk, self.private.pk, self.deleted.pk, uuid.uuid4()]:
            self.assertEqual(status(hidden), 404, hidden)
        Follow.objects.create(follower=self.me, followed=self.alice)
        self.assertEqual(status(self.friends.pk), 404)
        befriend(self.me, self.alice)
        self.assertEqual(status(self.friends.pk), 200)
        self.assertEqual(status(self.mine.pk), 200)
        Block.objects.create(blocker=self.alice, blocked=self.me)
        self.assertEqual(status(self.public.pk), 404)

    def test_one_shared_entry_has_no_n_plus_one(self):
        with self.assertNumQueries(1):
            self.client.get(reverse('v1:shared-entry', args=[self.public.pk]))

    def test_anonymous_is_refused(self):
        self.client.force_authenticate(None)
        for url in [reverse('v1:feed'), reverse('v1:user-detail', args=['alice']),
                    reverse('v1:work-entries', args=[self.work.pk]),
                    reverse('v1:shared-entry', args=[self.public.pk])]:
            self.assertEqual(self.client.get(url).status_code, 401)


class PaginationTests(SocialTestCase):
    def test_feed_pages_by_cursor_and_type(self):
        from vulubu import pagination
        Follow.objects.create(follower=self.me, followed=self.alice)
        books = [make_entry(self.alice, self.work) for _ in range(5)]
        make_entry(self.alice, self.film)
        original = pagination.PAGE_SIZE
        self.addCleanup(setattr, pagination, 'PAGE_SIZE', original)
        pagination.PAGE_SIZE = 2
        seen, params = [], {'type': 'book'}
        for _ in range(5):
            data = self.client.get(reverse('v1:feed'), params).json()
            seen += [e['id'] for e in data['results']]
            if not data['next']:
                break
            params = {'type': 'book', 'cursor': data['next']}
        self.assertEqual(seen, [str(e.pk) for e in sorted(books, key=lambda e: (e.created_at, e.pk), reverse=True)])
        self.assertEqual(self.client.get(reverse('v1:feed'), {'cursor': 'nope'}).status_code, 400)
        self.assertEqual(self.client.get(reverse('v1:feed'), {'type': 'poem'}).status_code, 400)


class WorkStatsTests(SocialTestCase):
    def test_readers_count_finished_shared_entries_of_active_accounts(self):
        make_entry(self.alice, self.work, 'public')
        make_entry(self.bob, self.work, 'friends', status='abandoned')
        make_entry(self.me, self.work, 'private')
        gone = make_user('gone@example.org', pseudo='gone')
        make_entry(gone, self.work, 'public')
        gone.is_active = False
        gone.save()
        stats = self.client.get(reverse('v1:work-detail', args=[self.work.pk])).json()['stats']
        self.assertEqual(stats['entry_count'], 1)
        self.assertEqual(stats['rating_objective_avg'], 4.0)
