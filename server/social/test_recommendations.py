"""SOC-10: recommend a work to mutual follows; the recipient accepts or declines."""
import uuid
from datetime import timedelta

from django.db import IntegrityError, transaction
from django.test import override_settings
from django.urls import reverse
from django.utils import timezone

from vulubu.testing import make_user

from .models import Block, Follow, Recommendation, Report
from .tests import SocialTestCase, make_work

SEND = reverse('v1:recommendations')
COUNT = reverse('v1:recommendations-count')


def accept_url(pk):
    return reverse('v1:recommendation-accept', args=[pk])


def decline_url(pk):
    return reverse('v1:recommendation-decline', args=[pk])


class RecommendationTestCase(SocialTestCase):
    def setUp(self):
        super().setUp()
        # Alice and I follow each other; I follow bob, who does not follow me back.
        Follow.objects.create(follower=self.me, followed=self.alice)
        Follow.objects.create(follower=self.alice, followed=self.me)
        Follow.objects.create(follower=self.me, followed=self.bob)

    def mutual(self, user):
        Follow.objects.get_or_create(follower=self.me, followed=user)
        Follow.objects.get_or_create(follower=user, followed=self.me)
        return user

    def send(self, recipients, work=None, message='', expected=201):
        response = self.client.post(SEND, {'work_id': str((work or self.work).pk), 'recipients': recipients,
                                           'message': message}, format='json')
        self.assertEqual(response.status_code, expected, response.content)
        return response.json()

    def received(self, user, sender=None, work=None, **extra):
        return Recommendation.objects.create(sender=sender or self.alice, recipient=user, work=work or self.work,
                                             **extra)


class ConstraintTests(RecommendationTestCase):
    def test_database_rules(self):
        Recommendation.objects.create(sender=self.me, recipient=self.alice, work=self.work)
        cases = [
            {'sender': self.me, 'recipient': self.alice, 'work': self.work},  # second pending one
            {'sender': self.me, 'recipient': self.me, 'work': self.work},  # to oneself
            {'sender': self.me, 'recipient': self.bob, 'work': self.work, 'message': 'x' * 281},
            {'sender': self.me, 'recipient': self.bob, 'work': self.work, 'status': 'accepted'},  # no answered_at
            {'sender': self.me, 'recipient': self.bob, 'work': self.work, 'answered_at': timezone.now()},
            {'sender': self.me, 'recipient': self.bob, 'work': self.work, 'status': 'lost',
             'answered_at': timezone.now()},
        ]
        for values in cases:
            with self.subTest(values), self.assertRaises(IntegrityError), transaction.atomic():
                Recommendation.objects.create(**values)
        # Once answered, the same work can be recommended again.
        Recommendation.objects.filter(recipient=self.alice).update(status='declined', answered_at=timezone.now())
        Recommendation.objects.create(sender=self.me, recipient=self.alice, work=self.work)


class FriendsTests(RecommendationTestCase):
    def test_only_mutual_follows_and_never_blocked_or_inactive_ones(self):
        carol = self.mutual(make_user('carol@example.org', pseudo='carol'))
        gone = self.mutual(make_user('gone@example.org', pseudo='gone'))
        gone.is_active = False
        gone.save()
        friends = self.client.get(reverse('v1:me-friends')).json()
        self.assertEqual([f['pseudo'] for f in friends], ['Alice', 'carol'])
        Block.objects.create(blocker=carol, blocked=self.me)
        friends = self.client.get(reverse('v1:me-friends')).json()
        self.assertEqual([f['pseudo'] for f in friends], ['Alice'])

    def test_who_already_has_this_work_pending_from_me(self):
        Recommendation.objects.create(sender=self.me, recipient=self.alice, work=self.work)
        url = reverse('v1:me-friends')
        self.assertTrue(self.client.get(url, {'work': self.work.pk}).json()[0]['already_recommended'])
        self.assertFalse(self.client.get(url, {'work': self.film.pk}).json()[0]['already_recommended'])
        self.assertEqual(self.client.get(url, {'work': uuid.uuid4()}).status_code, 404)
        self.assertEqual(self.client.get(url, {'work': 'nope'}).status_code, 404)


class SendTests(RecommendationTestCase):
    def test_send_to_a_mutual_follow(self):
        body = self.send(['ALICE'], message='  You will love the sandworms.  ')
        self.assertEqual(body, {'sent': 1})
        row = Recommendation.objects.get()
        self.assertEqual((row.sender, row.recipient, row.work, row.status), (self.me, self.alice, self.work,
                                                                              'pending'))
        self.assertEqual(row.message, 'You will love the sandworms.')

    def test_a_non_mutual_recipient_refuses_the_whole_send(self):
        body = self.send(['alice', 'bob', 'nobody'], expected=400)
        self.assertEqual(body['code'], 'not_mutual')
        self.assertIn('bob', body['detail'])
        self.assertIn('nobody', body['detail'])
        self.assertFalse(Recommendation.objects.exists())

    def test_a_pending_duplicate_is_skipped_but_counted(self):
        carol = self.mutual(make_user('carol@example.org', pseudo='carol'))
        self.send(['alice'])
        self.assertEqual(self.send(['alice', 'carol']), {'sent': 2})
        self.assertEqual(Recommendation.objects.filter(recipient=self.alice).count(), 1)
        self.assertEqual(Recommendation.objects.filter(recipient=carol).count(), 1)

    @override_settings(RECOMMENDATIONS_DAILY_LIMIT=2)
    def test_the_daily_cap_refuses_the_whole_send(self):
        carol = self.mutual(make_user('carol@example.org', pseudo='carol'))
        self.mutual(make_user('dan@example.org', pseudo='dan'))
        self.send(['alice', 'carol'])
        body = self.send(['dan'], work=self.film, expected=400)
        self.assertEqual(body['code'], 'daily_limit')
        self.assertEqual(Recommendation.objects.count(), 2)
        # Duplicates cost nothing; a day later the cap is free again.
        self.send(['alice', 'carol'])
        Recommendation.objects.update(created_at=timezone.now() - timedelta(days=1, minutes=1))
        self.send(['dan'], work=self.film)
        self.assertEqual(carol.recommendations_received.count(), 1)

    def test_invalid_sends(self):
        self.send([], expected=400)
        self.send(['alice'], message='x' * 281, expected=400)
        self.send(['alice'], work=make_work(title='Ubik'), expected=201)
        response = self.client.post(SEND, {'work_id': str(uuid.uuid4()), 'recipients': ['alice']}, format='json')
        self.assertEqual(response.status_code, 404)
        Block.objects.create(blocker=self.me, blocked=self.alice)
        self.send(['alice'], expected=400)

    def test_anonymous_is_refused(self):
        self.client.force_authenticate(None)
        for method, url in [('post', SEND), ('get', SEND), ('get', COUNT), ('get', reverse('v1:me-friends')),
                            ('post', accept_url(1)), ('post', decline_url(1))]:
            self.assertEqual(getattr(self.client, method)(url).status_code, 401, url)


class InboxTests(RecommendationTestCase):
    def test_my_pending_recommendations_newest_first_with_their_count(self):
        older = self.received(self.me, message='Read it!')
        newer = self.received(self.me, work=self.film)
        self.received(self.alice, sender=self.me)  # sent by me, not in my inbox
        self.received(self.me, work=make_work(title='Ubik'), status='declined', answered_at=timezone.now())
        rows = self.client.get(SEND).json()
        self.assertEqual([r['id'] for r in rows], [newer.pk, older.pk])
        self.assertEqual(rows[1]['sender'], {'pseudo': 'Alice', 'avatar_url': None})
        self.assertEqual((rows[1]['work']['title'], rows[1]['message']), ('Dune', 'Read it!'))
        self.assertNotIn('status', rows[0])
        self.assertEqual(self.client.get(COUNT).json(), {'pending': 2})

    def test_nothing_from_a_blocked_or_inactive_sender(self):
        self.received(self.me)
        carol = make_user('carol@example.org', pseudo='carol')
        self.received(self.me, sender=carol, work=self.film)
        carol.is_active = False
        carol.save()
        Block.objects.create(blocker=self.me, blocked=self.alice)
        self.assertEqual(self.client.get(SEND).json(), [])
        self.assertEqual(self.client.get(COUNT).json(), {'pending': 0})

    def test_decline_and_accept_when_the_work_is_already_in_my_list(self):
        first, second = self.received(self.me), self.received(self.me, work=self.film)
        self.assertEqual(self.client.post(decline_url(first.pk)).status_code, 204)
        self.assertEqual(self.client.post(accept_url(second.pk)).status_code, 204)
        first.refresh_from_db()
        second.refresh_from_db()
        self.assertEqual((first.status, second.status), ('declined', 'accepted'))
        self.assertIsNotNone(first.answered_at)
        self.assertEqual(self.client.get(COUNT).json(), {'pending': 0})
        # Answered, or not mine: unknown.
        self.assertEqual(self.client.post(decline_url(first.pk)).status_code, 404)
        sent = self.received(self.alice, sender=self.me)
        self.assertEqual(self.client.post(accept_url(sent.pk)).status_code, 404)

    def test_an_entry_of_mine_for_the_work_accepts_it_whatever_its_way(self):
        recommendation = self.received(self.me)
        other = self.received(self.me, work=self.film)
        response = self.client.put(reverse('v1:entry-detail', args=[uuid.uuid4()]),
                                   {'work_id': str(self.work.pk), 'status': 'planned'}, format='json')
        self.assertIn(response.status_code, (200, 201), response.content)
        recommendation.refresh_from_db()
        other.refresh_from_db()
        self.assertEqual(recommendation.status, 'accepted')
        self.assertIsNotNone(recommendation.answered_at)
        self.assertEqual(other.status, 'pending')


class ReportTests(RecommendationTestCase):
    def test_the_recipient_reports_a_message(self):
        recommendation = self.received(self.me, message='Rude words')
        response = self.client.post(reverse('v1:reports'), {'recommendation_id': recommendation.pk,
                                                            'reason': 'abuse'}, format='json')
        self.assertEqual(response.status_code, 201, response.content)
        self.assertEqual(Report.objects.get().target_recommendation, recommendation)

    def test_only_the_recipient_and_one_target(self):
        sent = self.received(self.alice, sender=self.me)
        response = self.client.post(reverse('v1:reports'), {'recommendation_id': sent.pk, 'reason': 'abuse'},
                                    format='json')
        self.assertEqual(response.status_code, 404)
        response = self.client.post(reverse('v1:reports'), {'recommendation_id': sent.pk, 'pseudo': 'alice',
                                                            'reason': 'abuse'}, format='json')
        self.assertEqual((response.status_code, response.json()['code']), (400, 'one_target'))
