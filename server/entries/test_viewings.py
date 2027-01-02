"""Issue #139: a viewing says where I watched a film or a series; the work page shows the latest of each."""
import uuid
from datetime import timedelta

from django.db import IntegrityError, transaction
from django.urls import reverse
from django.utils import timezone

from accounts.services import delete_account
from social.models import Block, Friendship
from vulubu.testing import VulubuTestCase, make_user

from .models import Entry, Viewing
from .tests import make_work


def viewing_url(viewing_id):
    return reverse('v1:viewing-detail', args=[viewing_id])


def work_viewings_url(work):
    return reverse('v1:work-viewings', args=[work.pk])


def make_viewing(user, work, platform='netflix', days_ago=0):
    viewing = Viewing.objects.create(id=uuid.uuid4(), user=user, work=work, work_type=work.type, platform=platform)
    if days_ago:
        Viewing.objects.filter(pk=viewing.pk).update(created_at=timezone.now() - timedelta(days=days_ago))
    return viewing


def set_visibility(user, visibility):
    user.profile.default_visibility = visibility
    user.profile.save(update_fields=['default_visibility'])


class ViewingConstraintTests(VulubuTestCase):
    def test_only_films_and_series_from_the_list(self):
        user = make_user()
        make_viewing(user, make_work('film'))
        make_viewing(user, make_work('series'), platform='other')
        book = make_work('book')
        cases = [{'work': book, 'work_type': 'book', 'platform': 'netflix'},
                 {'work': make_work('film'), 'work_type': 'film', 'platform': 'hulu'},
                 {'work': make_work('film'), 'work_type': 'series', 'platform': 'netflix'}]  # composite key
        for fields in cases:
            with self.subTest(**{k: str(v) for k, v in fields.items()}):
                with self.assertRaises(IntegrityError), transaction.atomic():
                    Viewing.objects.create(id=uuid.uuid4(), user=user, **fields)


class PutViewingTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.user = make_user()
        self.client.force_authenticate(self.user)
        self.film = make_work('film', 'Alien')

    def put(self, viewing_id, expected, **data):
        response = self.client.put(viewing_url(viewing_id), data, format='json')
        self.assertEqual(response.status_code, expected, response.content)
        return response.json() if response.content else None

    def test_create_is_idempotent(self):
        viewing_id = uuid.uuid4()
        data = self.put(viewing_id, 201, work_id=str(self.film.pk), platform='netflix')
        self.assertEqual((data['id'], data['work_id'], data['platform']), (str(viewing_id), str(self.film.pk), 'netflix'))
        self.assertIsNotNone(data['created_at'])
        again = self.put(viewing_id, 200, work_id=str(self.film.pk), platform='mubi')
        self.assertEqual((again['platform'], again['created_at']), ('mubi', data['created_at']))
        self.assertEqual(Viewing.objects.count(), 1)

    def test_refused(self):
        cases = [({'work_id': str(make_work('book').pk), 'platform': 'netflix'}, 'work_id'),
                 ({'work_id': str(uuid.uuid4()), 'platform': 'netflix'}, 'work_id'),
                 ({'work_id': str(self.film.pk), 'platform': 'hulu'}, 'platform'),
                 ({'work_id': str(self.film.pk)}, 'platform')]
        for data, field in cases:
            with self.subTest(**data):
                response = self.client.put(viewing_url(uuid.uuid4()), data, format='json')
                self.assertEqual(response.status_code, 400, response.content)
                self.assertIn(field, response.json()['errors'])
        self.assertFalse(Viewing.objects.exists())

    def test_someone_elses_id_is_not_found(self):
        other = make_viewing(make_user('max@example.org'), self.film)
        self.put(other.pk, 404, work_id=str(self.film.pk), platform='mubi')
        self.assertEqual(self.client.delete(viewing_url(other.pk)).status_code, 404)
        self.assertEqual(Viewing.objects.get(pk=other.pk).platform, 'netflix')

    def test_delete(self):
        mine = make_viewing(self.user, self.film)
        self.assertEqual(self.client.delete(viewing_url(mine.pk)).status_code, 204)
        self.assertFalse(Viewing.objects.exists())
        self.assertEqual(self.client.delete(viewing_url(mine.pk)).status_code, 404)

    def test_export_and_account_deletion(self):
        make_viewing(self.user, self.film, platform='arte')
        export = self.client.get(reverse('v1:me-export')).json()
        self.assertEqual([(v['work']['title'], v['platform']) for v in export['viewings']], [('Alien', 'arte')])
        delete_account(self.user)
        self.assertFalse(Viewing.objects.exists())


class WorkViewingsTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.me = make_user('me@example.org', pseudo='Moi')
        self.friend = make_user('ana@example.org', pseudo='Ana')
        self.stranger = make_user('bob@example.org', pseudo='Bob')
        Friendship.objects.create(**Friendship.pair(self.me, self.friend))
        self.film = make_work('film', 'Alien')
        self.client.force_authenticate(self.me)

    def rows(self):
        response = self.client.get(work_viewings_url(self.film))
        self.assertEqual(response.status_code, 200, response.content)
        return [(v['author']['pseudo'], v['platform']) for v in response.json()]

    def test_latest_of_each_person_mine_then_friends_then_others(self):
        set_visibility(self.friend, 'friends')
        set_visibility(self.stranger, 'public')
        make_viewing(self.stranger, self.film, 'max')
        make_viewing(self.friend, self.film, 'netflix', days_ago=10)
        make_viewing(self.friend, self.film, 'mubi', days_ago=2)
        make_viewing(self.me, self.film, 'arte', days_ago=30)
        make_viewing(self.friend, make_work('film', 'Autre'), 'canal_plus')
        self.assertEqual(self.rows(), [('Moi', 'arte'), ('Ana', 'mubi'), ('Bob', 'max')])
        data = self.client.get(work_viewings_url(self.film)).json()
        self.assertEqual([(v['is_mine'], v['is_friend']) for v in data], [(True, False), (False, True), (False, False)])

    def test_the_default_visibility_decides_now(self):
        make_viewing(self.friend, self.film)
        make_viewing(self.stranger, self.film)
        set_visibility(self.friend, 'private')
        set_visibility(self.stranger, 'friends')
        self.assertEqual(self.rows(), [])
        set_visibility(self.friend, 'friends')
        set_visibility(self.stranger, 'public')
        self.assertEqual(self.rows(), [('Ana', 'netflix'), ('Bob', 'netflix')])

    def test_blocked_suspended_and_turned_off_types_are_hidden(self):
        set_visibility(self.friend, 'public')
        set_visibility(self.stranger, 'public')
        make_viewing(self.friend, self.film)
        make_viewing(self.stranger, self.film)
        Block.objects.create(blocker=self.stranger, blocked=self.me)
        self.friend.profile.work_types = ['book', 'series']
        self.friend.profile.save(update_fields=['work_types'])
        self.assertEqual(self.rows(), [])
        self.friend.profile.work_types = None
        self.friend.profile.save(update_fields=['work_types'])
        self.friend.is_active = False
        self.friend.save(update_fields=['is_active'])
        self.assertEqual(self.rows(), [])

    def test_unknown_work_is_not_found(self):
        self.assertEqual(self.client.get(reverse('v1:work-viewings', args=[uuid.uuid4()])).status_code, 404)


class LatestViewingOnEntriesTests(VulubuTestCase):
    """Issue #139: an entry carries its author's latest viewing of the work (`latest_viewing`)."""

    def setUp(self):
        super().setUp()
        self.me = make_user('me@example.org', pseudo='Moi')
        self.client.force_authenticate(self.me)
        self.film = make_work('film', 'Alien')
        self.entry = Entry.objects.create(id=uuid.uuid4(), user=self.me, work=self.film, work_type='film',
                                          status='finished', medium='streaming', visibility='public')

    def test_my_entry_carries_my_latest_viewing(self):
        detail = reverse('v1:entry-detail', args=[self.entry.pk])
        self.assertIsNone(self.client.get(detail).json()['latest_viewing'])
        make_viewing(self.me, self.film, 'netflix', days_ago=5)
        make_viewing(self.me, self.film, 'arte', days_ago=1)
        make_viewing(make_user('ana@example.org'), self.film, 'max')
        self.assertEqual(self.client.get(detail).json()['latest_viewing'], 'arte')
        rows = self.client.get(reverse('v1:entry-list')).json()['results']
        self.assertEqual([r['latest_viewing'] for r in rows], ['arte'])

    def test_a_viewing_brings_my_entries_back_in_the_sync(self):
        Entry.objects.filter(pk=self.entry.pk).update(updated_at=timezone.now() - timedelta(hours=1))
        cursor = (timezone.now() - timedelta(minutes=30)).isoformat()
        since = lambda: self.client.get(reverse('v1:entry-list'), {'since': cursor}).json()['results']  # noqa: E731
        self.assertEqual(since(), [])
        viewing_id = uuid.uuid4()
        self.client.put(viewing_url(viewing_id), {'work_id': str(self.film.pk), 'platform': 'mubi'}, format='json')
        self.assertEqual([r['latest_viewing'] for r in since()], ['mubi'])
        Entry.objects.filter(pk=self.entry.pk).update(updated_at=timezone.now() - timedelta(hours=1))
        self.client.delete(viewing_url(viewing_id))
        self.assertEqual([r['latest_viewing'] for r in since()], [None])

    def test_a_shared_entry_shows_it_when_the_authors_viewings_are_visible(self):
        ana = make_user('ana@example.org', pseudo='Ana')
        theirs = Entry.objects.create(id=uuid.uuid4(), user=ana, work=self.film, work_type='film',
                                      status='finished', medium='streaming', visibility='public')
        make_viewing(ana, self.film, 'canal_plus')
        make_viewing(self.me, self.film, 'netflix')  # mine is not theirs
        shared = lambda: self.client.get(reverse('v1:shared-entry', args=[theirs.pk])).json()  # noqa: E731
        set_visibility(ana, 'public')
        self.assertEqual(shared()['latest_viewing'], 'canal_plus')
        rows = self.client.get(reverse('v1:work-entries', args=[self.film.pk])).json()['results']
        self.assertEqual({r['author']['pseudo']: r['latest_viewing'] for r in rows}, {'Ana': 'canal_plus', 'Moi': 'netflix'})
        # The entry is public, but her viewings follow her default visibility.
        set_visibility(ana, 'friends')
        self.assertIsNone(shared()['latest_viewing'])
        Friendship.objects.create(**Friendship.pair(self.me, ana))
        self.assertEqual(shared()['latest_viewing'], 'canal_plus')
