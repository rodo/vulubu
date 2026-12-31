"""CPT-6: export and account deletion."""
import uuid
from datetime import date

from django.urls import reverse

from accounts.models import User
from catalog.models import Work
from entries.models import Entry, Tag
from social.models import Follow, FriendRequest, Friendship
from vulubu import images
from vulubu.testing import VulubuTestCase, image_bytes, make_user

PASSWORD = 'Une-phrase-longue-42'


class RgpdTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.user = make_user('lea@example.org', pseudo='lea')
        self.other = make_user('max@example.org', pseudo='max')
        self.work = Work.objects.create(type='book', title='Dune', source='manual', created_by=self.user)
        self.entry = Entry.objects.create(id=uuid.uuid4(), user=self.user, work=self.work, work_type='book',
                                          status='finished', finished_on=date(2026, 1, 2), rating_objective=4, rating_personal=5,
                                          review='Superbe', visibility='private')
        tag = Tag.objects.create(user=self.user, label='SF')
        self.entry.tags.add(tag)
        Follow.objects.create(follower=self.user, followed=self.other)
        Follow.objects.create(follower=self.other, followed=self.user)
        Friendship.objects.create(**Friendship.pair(self.user, self.other))
        self.third = make_user('zoe@example.org', pseudo='zoe')
        FriendRequest.objects.create(sender=self.third, recipient=self.user)
        self.client.force_authenticate(self.user)

    def test_export_contains_everything_i_wrote(self):
        response = self.client.get(reverse('v1:me-export'))
        self.assertEqual(response.status_code, 200)
        self.assertIn('attachment', response['Content-Disposition'])
        data = response.json()
        self.assertEqual(data['account']['email'], 'lea@example.org')
        self.assertIsNone(data['account']['work_types'])  # issue #146: not chosen yet
        self.assertEqual(data['entries'][0]['review'], 'Superbe')
        self.assertEqual(data['entries'][0]['tags'], ['SF'])
        self.assertEqual(data['entries'][0]['work']['title'], 'Dune')
        self.assertEqual((data['following'], data['followers']), (['max'], ['max']))
        self.assertEqual((data['friends'], data['friend_requests_sent'], data['friend_requests_received']),
                         (['max'], [], ['zoe']))

    def test_delete_needs_the_password(self):
        response = self.client.delete(reverse('v1:me'), {'password': 'wrong'}, format='json')
        self.assertEqual(response.status_code, 400)
        self.assertEqual(self.client.delete(reverse('v1:me'), {}, format='json').status_code, 400)
        self.assertTrue(User.objects.filter(pk=self.user.pk).exists())

    def test_delete_removes_personal_data_and_keeps_the_catalogue(self):
        from accounts import services
        services.set_avatar(self.user.profile, image_bytes(300, 300))
        avatar = self.user.profile.avatar
        with self.captureOnCommitCallbacks(execute=True):
            response = self.client.delete(reverse('v1:me'), {'password': PASSWORD}, format='json')
        self.assertEqual(response.status_code, 204)
        self.assertFalse(User.objects.filter(pk=self.user.pk).exists())
        self.assertFalse(Entry.objects.filter(pk=self.entry.pk).exists())
        self.assertFalse(Tag.objects.exists())
        self.assertFalse(Follow.objects.exists())
        self.assertFalse(Friendship.objects.exists())
        self.assertFalse(FriendRequest.objects.exists())
        self.work.refresh_from_db()
        self.assertIsNone(self.work.created_by)
        from django.core.files.storage import default_storage
        self.assertFalse(default_storage.exists(avatar))
        self.assertEqual(images.media_url(None), None)

    def test_tokens_stop_working_after_deletion(self):
        self.client.force_authenticate(None)
        tokens = self.client.post(reverse('v1:token'), {'email': 'lea@example.org', 'password': PASSWORD},
                                  format='json').json()
        self.client.credentials(HTTP_AUTHORIZATION=f"Bearer {tokens['access']}")
        self.assertEqual(self.client.delete(reverse('v1:me'), {'password': PASSWORD}, format='json').status_code, 204)
        self.client.credentials()
        refreshed = self.client.post(reverse('v1:token-refresh'), {'refresh': tokens['refresh']}, format='json')
        self.assertEqual(refreshed.status_code, 401)
