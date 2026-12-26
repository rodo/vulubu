"""SOC-8 (block, report) and decision 20 (private review, shared note)."""
import uuid

from django.contrib.admin.sites import site
from django.db import IntegrityError, transaction
from django.test import RequestFactory, TestCase, override_settings
from django.urls import reverse

from vulubu.testing import make_user

from .admin import ReportAdmin
from .models import Block, Follow, Report
from .tests import SocialTestCase, make_entry, make_work


class BlockConstraintTests(TestCase):
    def test_unique_and_not_self(self):
        a, b = make_user('aaa@example.org'), make_user('bbb@example.org')
        Block.objects.create(blocker=a, blocked=b)
        with self.assertRaises(IntegrityError), transaction.atomic():
            Block.objects.create(blocker=a, blocked=b)
        with self.assertRaises(IntegrityError), transaction.atomic():
            Block.objects.create(blocker=a, blocked=a)

    def test_a_report_has_exactly_one_target_and_a_known_reason(self):
        a, b = make_user('aaa@example.org'), make_user('bbb@example.org')
        with self.assertRaises(IntegrityError), transaction.atomic():
            Report.objects.create(reporter=a, reason='spam')
        entry = make_entry(b, make_work())
        with self.assertRaises(IntegrityError), transaction.atomic():
            Report.objects.create(reporter=a, target_user=b, target_entry=entry, reason='spam')
        with self.assertRaises(IntegrityError), transaction.atomic():
            Report.objects.create(reporter=a, target_user=b, reason='boring')
        with self.assertRaises(IntegrityError), transaction.atomic():
            Report.objects.create(reporter=a, target_user=b, reason='other', comment='x' * 1001)


class SharedNoteTests(SocialTestCase):
    def test_others_see_the_shared_note_never_the_review(self):
        make_entry(self.alice, self.work, review='Only for me', shared_note='For everybody')
        data = self.client.get(reverse('v1:user-entries', args=['alice'])).json()['results'][0]
        self.assertEqual(data['shared_note'], 'For everybody')
        self.assertNotIn('review', data)
        self.assertNotIn('tags', data)
        work_page = self.client.get(reverse('v1:work-entries', args=[self.work.pk])).json()['results'][0]
        self.assertNotIn('review', work_page)

    def test_a_private_entry_shares_nothing(self):
        make_entry(self.alice, self.work, 'private', shared_note='Hidden')
        self.assertEqual(self.client.get(reverse('v1:user-entries', args=['alice'])).json()['results'], [])

    def test_my_own_entries_keep_both_texts(self):
        response = self.client.put(reverse('v1:entry-detail', args=[uuid.uuid4()]), {
            'work_id': str(self.work.pk), 'review': 'Mine', 'shared_note': 'Ours',
        }, format='json')
        self.assertEqual(response.status_code, 201, response.content)
        self.assertEqual((response.json()['review'], response.json()['shared_note']), ('Mine', 'Ours'))
        too_long = self.client.put(reverse('v1:entry-detail', args=[uuid.uuid4()]), {
            'work_id': str(self.work.pk), 'shared_note': 'x' * 5001,
        }, format='json')
        self.assertEqual(too_long.status_code, 400)
        export = self.client.get(reverse('v1:me-export')).json()['entries'][0]
        self.assertEqual((export['review'], export['shared_note']), ('Mine', 'Ours'))


class BlockTests(SocialTestCase):
    def url(self, pseudo):
        return reverse('v1:user-block', args=[pseudo])

    def test_block_is_idempotent_and_ends_the_follows_both_ways(self):
        Follow.objects.create(follower=self.me, followed=self.alice)
        Follow.objects.create(follower=self.alice, followed=self.me)
        self.assertEqual(self.client.post(self.url('alice')).status_code, 201)
        self.assertEqual(self.client.post(self.url('ALICE')).status_code, 200)
        self.assertFalse(Follow.objects.filter(follower=self.me, followed=self.alice).exists())
        self.assertFalse(Follow.objects.filter(follower=self.alice, followed=self.me).exists())
        self.assertEqual([p['pseudo'] for p in self.client.get(reverse('v1:me-blocked')).json()], ['Alice'])
        self.assertEqual(self.client.delete(self.url('alice')).status_code, 204)
        self.assertEqual(self.client.delete(self.url('alice')).status_code, 204)
        self.assertEqual(self.client.get(reverse('v1:me-blocked')).json(), [])

    def test_cannot_block_myself(self):
        response = self.client.post(self.url('moi'))
        self.assertEqual((response.status_code, response.json()['code']), (400, 'block_self'))

    def test_neither_side_sees_the_other(self):
        make_entry(self.alice, self.work, shared_note='Alice says')
        make_entry(self.me, self.work, shared_note='I say')
        self.client.post(self.url('alice'))
        # I blocked Alice: her entries disappear, her page stays so that I can unblock.
        self.assertEqual(self.ids(self.client.get(reverse('v1:user-entries', args=['alice']))), set())
        page = self.client.get(reverse('v1:user-detail', args=['alice'])).json()
        self.assertTrue(page['is_blocked'])
        self.assertEqual(page['entry_counts']['book'], 0)
        self.assertEqual(len(self.ids(self.client.get(reverse('v1:work-entries', args=[self.work.pk])))), 1)
        self.assertEqual(self.client.get(reverse('v1:user-search'), {'q': 'ali'}).json(), [])
        # Alice, blocked: I do not exist for her.
        self.client.force_authenticate(self.alice)
        self.assertEqual(self.client.get(reverse('v1:user-detail', args=['moi'])).status_code, 404)
        self.assertEqual(self.client.get(reverse('v1:user-entries', args=['moi'])).status_code, 404)
        self.assertEqual(self.client.post(reverse('v1:user-follow', args=['moi'])).status_code, 404)
        self.assertEqual(self.client.get(reverse('v1:user-search'), {'q': 'mo'}).json(), [])
        self.assertEqual(len(self.ids(self.client.get(reverse('v1:work-entries', args=[self.work.pk])))), 1)

    def test_i_must_unblock_to_follow_again(self):
        self.client.post(self.url('alice'))
        response = self.client.post(reverse('v1:user-follow', args=['alice']))
        self.assertEqual((response.status_code, response.json()['code']), (400, 'blocked'))
        self.client.delete(self.url('alice'))
        self.assertEqual(self.client.post(reverse('v1:user-follow', args=['alice'])).status_code, 201)

    def test_community_figures_still_count_everybody(self):
        for user in (self.alice, self.bob):
            make_entry(user, self.work)
        self.client.post(self.url('alice'))
        stats = self.client.get(reverse('v1:work-detail', args=[self.work.pk])).json()['stats']
        self.assertEqual(stats['entry_count'], 2)  # aggregates reveal nobody


class ReportTests(SocialTestCase):
    def post(self, expected, **data):
        response = self.client.post(reverse('v1:reports'), data, format='json')
        self.assertEqual(response.status_code, expected, response.content)
        return response

    def test_report_a_user_or_a_visible_entry(self):
        self.post(201, pseudo='alice', reason='spam', comment='Ads everywhere')
        entry = make_entry(self.bob, self.work, shared_note='Spoils the end')
        self.post(201, entry_id=str(entry.pk), reason='spoiler')
        reports = Report.objects.order_by('id')
        self.assertEqual([(r.target_user_id, r.target_entry_id, r.reason, r.status) for r in reports], [
            (self.alice.pk, None, 'spam', 'open'), (None, entry.pk, 'spoiler', 'open'),
        ])
        self.assertEqual(reports[0].reporter, self.me)

    def test_what_cannot_be_reported(self):
        self.post(400, reason='spam')  # no target
        self.post(400, pseudo='alice', entry_id=str(uuid.uuid4()), reason='spam')  # two targets
        self.post(400, pseudo='alice', reason='boring')
        self.post(400, pseudo='alice', reason='other', comment='x' * 1001)
        self.assertEqual(self.post(400, pseudo='moi', reason='spam').json()['code'], 'report_self')
        self.post(404, pseudo='nobody', reason='spam')
        hidden = make_entry(self.bob, self.work, 'private')
        mine = make_entry(self.me, self.work)
        self.post(404, entry_id=str(hidden.pk), reason='abuse')
        self.post(404, entry_id=str(mine.pk), reason='abuse')
        self.post(404, entry_id=str(uuid.uuid4()), reason='abuse')
        self.assertEqual(Report.objects.count(), 0)

    @override_settings(REST_FRAMEWORK={'DEFAULT_THROTTLE_RATES': {}, 'EXCEPTION_HANDLER':
                                       'vulubu.exceptions.api_exception_handler'})
    def test_the_throttle_works_without_a_configured_rate(self):
        from .views import ReportThrottle

        throttle = ReportThrottle()
        throttle.scope = 'reports'
        self.assertEqual(throttle.get_rate(), '20/hour')

    def test_moderators_close_reports_in_the_admin(self):
        entry = make_entry(self.bob, self.work, shared_note='Rude words')
        Report.objects.create(reporter=self.me, target_entry=entry, reason='abuse')
        Report.objects.create(reporter=self.me, target_user=self.alice, reason='spam')
        model_admin = ReportAdmin(Report, site)
        self.assertEqual(model_admin.reported_note(Report.objects.get(target_entry=entry)), 'Rude words')
        request = RequestFactory().post('/')
        model_admin.dismiss(request, Report.objects.filter(target_user=self.alice))
        model_admin.mark_actioned(request, Report.objects.filter(target_entry=entry))
        self.assertEqual(sorted(Report.objects.values_list('status', flat=True)), ['actioned', 'dismissed'])
        self.assertFalse(Report.objects.filter(resolved_at__isnull=True).exists())

    def test_deleting_the_reporter_keeps_the_report(self):
        Report.objects.create(reporter=self.bob, target_user=self.alice, reason='spam')
        self.bob.delete()
        self.assertIsNone(Report.objects.get().reporter_id)


class AnonymousTests(SocialTestCase):
    def test_anonymous_is_refused(self):
        self.client.force_authenticate(None)
        for method, url in [('post', reverse('v1:user-block', args=['alice'])), ('get', reverse('v1:me-blocked')),
                            ('post', reverse('v1:reports'))]:
            self.assertEqual(getattr(self.client, method)(url).status_code, 401, url)


