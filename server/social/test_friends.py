"""SOC-11 (decision 34): a friend request, accepted by the other; following stays free."""
from datetime import timedelta

from django.db import IntegrityError, transaction
from django.test import override_settings
from django.urls import reverse
from django.utils import timezone

from vulubu.testing import make_user

from .models import Block, Follow, FriendRequest, Friendship
from .tests import SocialTestCase, befriend

REQUESTS = reverse('v1:me-friend-requests')
COUNT = reverse('v1:me-friend-requests-count')


def friend_url(pseudo):
    return reverse('v1:user-friend', args=[pseudo])


def accept_url(pk):
    return reverse('v1:friend-request-accept', args=[pk])


def decline_url(pk):
    return reverse('v1:friend-request-decline', args=[pk])


class ConstraintTests(SocialTestCase):
    def test_a_pair_is_stored_once_smaller_id_first(self):
        befriend(self.alice, self.me)
        for row in [Friendship.pair(self.me, self.alice), Friendship.pair(self.alice, self.me)]:
            with self.assertRaises(IntegrityError), transaction.atomic():
                Friendship.objects.create(**row)
        low, high = sorted([self.me.pk, self.bob.pk])
        for a, b in [(high, low), (low, low)]:
            with self.assertRaises(IntegrityError), transaction.atomic():
                Friendship.objects.create(user_a_id=a, user_b_id=b)

    def test_request_rules(self):
        FriendRequest.objects.create(sender=self.me, recipient=self.alice)
        cases = [
            {'sender': self.me, 'recipient': self.alice},  # one row per direction
            {'sender': self.me, 'recipient': self.me},
            {'sender': self.me, 'recipient': self.bob, 'status': 'accepted'},
            {'sender': self.me, 'recipient': self.bob, 'status': 'declined'},  # no answered_at
            {'sender': self.me, 'recipient': self.bob, 'answered_at': timezone.now()},  # pending, answered
        ]
        for case in cases:
            with self.subTest(case=case), self.assertRaises(IntegrityError), transaction.atomic():
                FriendRequest.objects.create(**case)
        # The other direction is another row.
        FriendRequest.objects.create(sender=self.alice, recipient=self.me)


class RequestTests(SocialTestCase):
    def profile(self, pseudo='alice'):
        return self.client.get(reverse('v1:user-detail', args=[pseudo])).json()

    def as_user(self, user):
        self.client.force_authenticate(user)

    def test_send_then_accepted_makes_friends_who_follow_each_other(self):
        response = self.client.post(friend_url('ALICE'))
        self.assertEqual((response.status_code, response.json()), (201, {'state': 'sent'}))
        self.assertEqual(self.client.post(friend_url('alice')).json(), {'state': 'sent'})  # idempotent
        self.assertEqual(FriendRequest.objects.count(), 1)
        self.assertEqual(self.profile()['friend_request'], 'sent')
        self.assertFalse(Follow.objects.exists())  # a request alone follows nobody

        self.as_user(self.alice)
        self.assertEqual(self.client.get(COUNT).json(), {'pending': 1})
        [row] = self.client.get(REQUESTS).json()
        self.assertEqual(row['sender'], {'pseudo': 'Moi', 'avatar_url': None})
        self.assertEqual(self.profile('moi')['friend_request'], 'received')
        self.assertEqual(self.client.post(accept_url(row['id'])).status_code, 204)

        self.assertTrue(Friendship.objects.filter(**Friendship.pair(self.me, self.alice)).exists())
        self.assertEqual(Follow.objects.filter(follower__in=[self.me, self.alice],
                                               followed__in=[self.me, self.alice]).count(), 2)
        self.assertFalse(FriendRequest.objects.exists())
        self.assertEqual(self.client.get(COUNT).json(), {'pending': 0})
        profile = self.profile('moi')
        self.assertEqual((profile['is_friend'], profile['friend_request'], profile['friends_count']),
                         (True, 'none', 1))
        self.assertEqual(self.client.post(accept_url(row['id'])).status_code, 404)  # answered
        self.as_user(self.me)
        self.assertEqual(self.client.post(friend_url('alice')).json(), {'state': 'friends'})
        self.assertEqual([f['pseudo'] for f in self.client.get(reverse('v1:me-friends')).json()], ['Alice'])

    def test_asking_someone_who_asked_me_accepts_their_request(self):
        FriendRequest.objects.create(sender=self.alice, recipient=self.me)
        self.assertEqual(self.client.post(friend_url('alice')).json(), {'state': 'friends'})
        self.assertTrue(Friendship.objects.exists())
        self.assertFalse(FriendRequest.objects.exists())

    def test_a_refusal_is_silent_and_a_new_request_waits_30_days(self):
        FriendRequest.objects.create(sender=self.me, recipient=self.alice)
        self.as_user(self.alice)
        request_id = self.client.get(REQUESTS).json()[0]['id']
        self.assertEqual(self.client.post(decline_url(request_id)).status_code, 204)
        self.assertEqual(self.client.get(REQUESTS).json(), [])
        self.assertFalse(Friendship.objects.exists())

        self.as_user(self.me)
        self.assertEqual(self.profile()['friend_request'], 'none')  # as if never sent
        response = self.client.post(friend_url('alice'))
        self.assertEqual((response.status_code, response.json()['code']), (400, 'too_soon'))
        FriendRequest.objects.update(answered_at=timezone.now() - timedelta(days=30, minutes=1))
        self.assertEqual(self.client.post(friend_url('alice')).json(), {'state': 'sent'})
        row = FriendRequest.objects.get()
        self.assertEqual((row.status, row.answered_at), ('pending', None))

    @override_settings(FRIEND_REQUEST_RETRY_DAYS=0)
    def test_the_delay_is_a_setting(self):
        FriendRequest.objects.create(sender=self.me, recipient=self.alice, status='declined',
                                     answered_at=timezone.now())
        self.assertEqual(self.client.post(friend_url('alice')).json(), {'state': 'sent'})

    def test_cancel_my_request_or_end_the_friendship_follows_stay(self):
        self.client.post(friend_url('alice'))
        self.assertEqual(self.client.delete(friend_url('alice')).status_code, 204)
        self.assertFalse(FriendRequest.objects.exists())

        befriend(self.me, self.alice)
        Follow.objects.create(follower=self.me, followed=self.alice)
        self.as_user(self.alice)  # either friend can end it
        self.assertEqual(self.client.delete(friend_url('moi')).status_code, 204)
        self.assertFalse(Friendship.objects.exists())
        self.assertTrue(Follow.objects.filter(follower=self.me, followed=self.alice).exists())
        self.assertEqual(self.client.delete(friend_url('nobody')).status_code, 204)

    def test_cancel_only_never_ends_a_friendship_accepted_meanwhile(self):
        self.client.post(friend_url('alice'))
        response = self.client.delete(friend_url('alice') + '?cancel=request')
        self.assertEqual((response.status_code, response.json()), (200, {'state': 'none'}))
        self.assertFalse(FriendRequest.objects.exists())

        # They accepted after my page was read: my "Request sent" tap keeps the friendship.
        befriend(self.me, self.alice)
        response = self.client.delete(friend_url('alice') + '?cancel=request')
        self.assertEqual(response.json(), {'state': 'friends'})
        self.assertTrue(Friendship.objects.exists())
        self.assertEqual(self.client.delete(friend_url('nobody') + '?cancel=request').json(),
                         {'state': 'none'})

    def test_cancelling_does_not_touch_their_request(self):
        FriendRequest.objects.create(sender=self.alice, recipient=self.me)
        self.client.delete(friend_url('alice'))
        self.assertTrue(FriendRequest.objects.exists())

    def test_refused_requests(self):
        response = self.client.post(friend_url('moi'))
        self.assertEqual((response.status_code, response.json()['code']), (400, 'friend_self'))
        Block.objects.create(blocker=self.me, blocked=self.alice)
        response = self.client.post(friend_url('alice'))
        self.assertEqual((response.status_code, response.json()['code']), (400, 'blocked'))
        Block.objects.create(blocker=self.bob, blocked=self.me)
        self.assertEqual(self.client.post(friend_url('bob')).status_code, 404)  # bob does not exist for me
        self.assertEqual(self.client.post(friend_url('nobody')).status_code, 404)
        self.assertFalse(FriendRequest.objects.exists())

    def test_only_my_pending_requests_can_be_answered(self):
        theirs = FriendRequest.objects.create(sender=self.alice, recipient=self.bob)
        mine = FriendRequest.objects.create(sender=self.me, recipient=self.alice)
        for pk in [theirs.pk, mine.pk, 99999]:
            self.assertEqual(self.client.post(accept_url(pk)).status_code, 404)
            self.assertEqual(self.client.post(decline_url(pk)).status_code, 404)
        self.assertFalse(Friendship.objects.exists())

    def test_requests_from_blocked_or_inactive_senders_are_hidden(self):
        carol = make_user('carol@example.org', pseudo='carol')
        gone = make_user('gone@example.org', pseudo='gone')
        for sender in [self.alice, self.bob, carol, gone]:
            FriendRequest.objects.create(sender=sender, recipient=self.me)
        FriendRequest.objects.filter(sender=carol).update(created_at=timezone.now() + timedelta(seconds=1))
        Block.objects.create(blocker=self.me, blocked=self.bob)
        gone.is_active = False
        gone.save()
        self.assertEqual([r['sender']['pseudo'] for r in self.client.get(REQUESTS).json()], ['carol', 'Alice'])
        self.assertEqual(self.client.get(COUNT).json(), {'pending': 2})

    def test_blocking_ends_the_friendship_the_requests_and_the_follows(self):
        befriend(self.me, self.alice)
        Follow.objects.create(follower=self.alice, followed=self.me)
        FriendRequest.objects.create(sender=self.me, recipient=self.bob)
        FriendRequest.objects.create(sender=self.bob, recipient=self.me, status='declined',
                                     answered_at=timezone.now())
        self.client.post(reverse('v1:user-block', args=['alice']))
        self.client.post(reverse('v1:user-block', args=['bob']))
        self.assertFalse(Friendship.objects.exists())
        self.assertFalse(FriendRequest.objects.exists())
        self.assertFalse(Follow.objects.exists())

    def test_anonymous_is_refused(self):
        self.client.force_authenticate(None)
        for url in [REQUESTS, COUNT]:
            self.assertEqual(self.client.get(url).status_code, 401)
        self.assertEqual(self.client.post(friend_url('alice')).status_code, 401)
