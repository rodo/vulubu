import re

from django.core import mail, signing
from django.test import override_settings
from django.urls import reverse
from django.utils import timezone
from rest_framework_simplejwt.tokens import RefreshToken

from vulubu.testing import VulubuTestCase, image_bytes, make_user

from .models import Profile, User
from .services import make_verification_token
from .tasks import send_email

PASSWORD = 'Une-phrase-longue-42'


class EmailJobsMixin:
    def run_email_jobs(self):
        """Run the deferred e-mail jobs synchronously; return the sent messages."""
        for job in self.jobs_of('send_email'):
            send_email(**job['args'])
        return mail.outbox


class RegisterTests(EmailJobsMixin, VulubuTestCase):
    url = reverse('v1:register')

    def register(self, **data):
        payload = {'email': 'Lea@Example.org', 'password': PASSWORD, 'pseudo': 'lea', 'language': 'fr', **data}
        with self.captureOnCommitCallbacks(execute=True):
            return self.client.post(self.url, payload, format='json')

    def test_register_creates_an_unverified_account_and_sends_a_link(self):
        response = self.register()
        self.assertEqual(response.status_code, 201, response.content)
        self.assertEqual(response.json()['email'], 'lea@example.org')
        self.assertFalse(response.json()['email_verified'])
        user = User.objects.get(email='lea@example.org')
        self.assertIsNone(user.email_verified_at)
        self.assertEqual(user.profile.default_visibility, 'private')

        sent = self.run_email_jobs()
        self.assertEqual(len(sent), 1)
        self.assertEqual(sent[0].to, ['lea@example.org'])
        self.assertIn('Bonjour lea', sent[0].body)  # in the user's language
        link = re.search(r'https?://\S+/accounts/verify-email/\S+/', sent[0].body).group(0)
        self.assertTrue(link.startswith('http://testserver/') or link.startswith('http'))

    def test_register_refuses_a_taken_email_whatever_the_case(self):
        make_user('lea@example.org', pseudo='other')
        response = self.register(email='LEA@example.org')
        self.assertEqual(response.status_code, 400)
        self.assertEqual(response.json()['code'], 'invalid')
        self.assertIn('email', response.json()['errors'])

    def test_register_refuses_a_taken_pseudo_whatever_the_case(self):
        make_user('other@example.org', pseudo='Lea')
        response = self.register(pseudo='lea')
        self.assertEqual(response.status_code, 400)
        self.assertIn('pseudo', response.json()['errors'])

    def test_register_checks_the_pseudo_format(self):
        for pseudo in ['ab', 'with space', 'é' * 5, 'x' * 31]:
            with self.subTest(pseudo=pseudo):
                self.assertEqual(self.register(pseudo=pseudo).status_code, 400)

    def test_register_refuses_a_weak_password(self):
        response = self.register(password='123456')
        self.assertEqual(response.status_code, 400)
        self.assertFalse(User.objects.exists())

    def test_authentication_is_throttled_per_ip(self):
        self.set_throttle_rates({'auth': '2/min', 'lookup': '30/min'})
        url = reverse('v1:password-reset')
        codes = [self.client.post(url, {'email': 'x@example.org'}, format='json').status_code for _ in range(3)]
        self.assertEqual(codes, [204, 204, 429])
        self.assertEqual(self.client.post(url, {'email': 'x@example.org'}, format='json').json()['code'], 'throttled')


class VerifyEmailTests(VulubuTestCase):
    def test_the_link_verifies_the_address(self):
        user = make_user(verified=False)
        response = self.client.get(reverse('accounts:verify-email', args=[make_verification_token(user)]))
        self.assertEqual(response.status_code, 200)
        user.refresh_from_db()
        self.assertIsNotNone(user.email_verified_at)

    def test_a_forged_or_expired_link_is_refused(self):
        user = make_user(verified=False)
        token = make_verification_token(user)
        response = self.client.get(reverse('accounts:verify-email', args=[token[:-2] + 'xx']))
        self.assertEqual(response.status_code, 400)
        with override_settings(EMAIL_VERIFICATION_MAX_AGE=timezone.timedelta(seconds=-1)):
            response = self.client.get(reverse('accounts:verify-email', args=[token]))
        self.assertEqual(response.status_code, 400)
        user.refresh_from_db()
        self.assertIsNone(user.email_verified_at)

    def test_a_link_for_an_old_address_is_refused(self):
        user = make_user(verified=False)
        token = make_verification_token(user)
        user.email = 'new@example.org'
        user.save()
        response = self.client.get(reverse('accounts:verify-email', args=[token]))
        self.assertEqual(response.status_code, 400)

    def test_resend_gives_the_same_answer_for_unknown_addresses(self):
        make_user(verified=False)
        url = reverse('v1:verify-email-resend')
        with self.captureOnCommitCallbacks(execute=True):
            known = self.client.post(url, {'email': 'LEA@example.org'}, format='json')
            unknown = self.client.post(url, {'email': 'nobody@example.org'}, format='json')
        self.assertEqual((known.status_code, unknown.status_code), (204, 204))
        self.assertEqual(len(self.jobs_of('send_email')), 1)


class TokenTests(VulubuTestCase):
    url = reverse('v1:token')

    def test_login_with_email_in_any_case(self):
        make_user()
        response = self.client.post(self.url, {'email': 'LEA@example.org', 'password': PASSWORD}, format='json')
        self.assertEqual(response.status_code, 200, response.content)
        self.assertIn('access', response.json())
        self.assertIn('refresh', response.json())

    def test_login_refused_with_a_wrong_password(self):
        make_user()
        response = self.client.post(self.url, {'email': 'lea@example.org', 'password': 'wrong'}, format='json')
        self.assertEqual(response.status_code, 401)
        self.assertEqual(response.json()['code'], 'no_active_account')

    def test_login_refused_until_the_email_is_verified(self):
        make_user(verified=False)
        response = self.client.post(self.url, {'email': 'lea@example.org', 'password': PASSWORD}, format='json')
        self.assertEqual(response.status_code, 403)
        self.assertEqual(response.json()['code'], 'email_not_verified')

    def test_refresh_rotates_and_blacklists_the_old_token(self):
        user = make_user()
        refresh = str(RefreshToken.for_user(user))
        url = reverse('v1:token-refresh')
        first = self.client.post(url, {'refresh': refresh}, format='json')
        self.assertEqual(first.status_code, 200)
        self.assertNotEqual(first.json()['refresh'], refresh)
        again = self.client.post(url, {'refresh': refresh}, format='json')
        self.assertEqual(again.status_code, 401)

    def test_logout_blacklists_the_refresh_token(self):
        user = make_user()
        refresh = str(RefreshToken.for_user(user))
        response = self.client.post(reverse('v1:logout'), {'refresh': refresh}, format='json')
        self.assertEqual(response.status_code, 204)
        response = self.client.post(reverse('v1:token-refresh'), {'refresh': refresh}, format='json')
        self.assertEqual(response.status_code, 401)
        # Logging out twice is not an error.
        self.assertEqual(self.client.post(reverse('v1:logout'), {'refresh': refresh}, format='json').status_code, 204)

    def test_an_access_token_opens_the_api(self):
        user = make_user()
        access = str(RefreshToken.for_user(user).access_token)
        self.client.credentials(HTTP_AUTHORIZATION=f'Bearer {access}')
        self.assertEqual(self.client.get(reverse('v1:me')).status_code, 200)


class PasswordResetTests(EmailJobsMixin, VulubuTestCase):
    url = reverse('v1:password-reset')

    def request_reset(self, email):
        with self.captureOnCommitCallbacks(execute=True):
            return self.client.post(self.url, {'email': email}, format='json')

    def test_same_answer_for_unknown_addresses(self):
        self.assertEqual(self.request_reset('nobody@example.org').status_code, 204)
        self.assertEqual(self.jobs_of('send_email'), [])

    def test_the_link_lets_the_user_choose_a_new_password(self):
        user = make_user()
        self.assertEqual(self.request_reset('Lea@example.org').status_code, 204)
        body = self.run_email_jobs()[0].body
        path = re.search(r'/accounts/reset/\S+/\S+/', body).group(0)

        page = self.client.get(path, follow=True)
        self.assertEqual(page.status_code, 200)
        self.assertTrue(page.context['validlink'])
        form_url = page.redirect_chain[-1][0]
        new_password = 'Un-autre-mot-de-passe-77'
        done = self.client.post(form_url, {'new_password1': new_password, 'new_password2': new_password}, follow=True)
        self.assertEqual(done.status_code, 200)
        user.refresh_from_db()
        self.assertTrue(user.check_password(new_password))

        # The link works only once.
        self.assertFalse(self.client.get(path, follow=True).context['validlink'])


class MeTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.user = make_user()
        self.client.force_authenticate(self.user)

    def test_anonymous_is_refused(self):
        self.client.force_authenticate(None)
        response = self.client.get(reverse('v1:me'))
        self.assertEqual(response.status_code, 401)
        self.assertEqual(response.json()['code'], 'not_authenticated')

    def test_get_my_profile(self):
        data = self.client.get(reverse('v1:me')).json()
        self.assertEqual(data['email'], 'lea@example.org')
        self.assertEqual(data['pseudo'], 'lea')
        self.assertTrue(data['email_verified'])
        self.assertIsNone(data['avatar_url'])

    def test_update_my_profile(self):
        response = self.client.patch(reverse('v1:me'), {
            'pseudo': 'Lea_B', 'bio': 'Lectrice.', 'default_visibility': 'friends', 'language': 'en',
        }, format='json')
        self.assertEqual(response.status_code, 200, response.content)
        profile = Profile.objects.get(user=self.user)
        self.assertEqual((profile.pseudo, profile.bio, profile.default_visibility, profile.language),
                         ('Lea_B', 'Lectrice.', 'friends', 'en'))

    def test_followers_is_read_as_friends(self):
        """Decision 34: the Android app up to 0.7.30 still sends the old name."""
        response = self.client.patch(reverse('v1:me'), {'default_visibility': 'followers'}, format='json')
        self.assertEqual(response.status_code, 200, response.content)
        self.assertEqual(response.json()['default_visibility'], 'friends')
        self.assertEqual(Profile.objects.get(user=self.user).default_visibility, 'friends')

    def test_email_and_staff_flag_are_read_only(self):
        self.client.patch(reverse('v1:me'), {'email': 'x@example.org', 'is_staff': True}, format='json')
        self.user.refresh_from_db()
        self.assertEqual(self.user.email, 'lea@example.org')
        self.assertFalse(self.user.is_staff)

    def test_update_refuses_invalid_values(self):
        make_user('other@example.org', pseudo='taken')
        for data in [{'pseudo': 'TAKEN'}, {'pseudo': 'a b'}, {'bio': 'x' * 501},
                     {'default_visibility': 'everyone'}, {'language': 'de'}]:
            with self.subTest(data=data):
                self.assertEqual(self.client.patch(reverse('v1:me'), data, format='json').status_code, 400)

    def test_keeping_my_own_pseudo_with_another_case_is_allowed(self):
        response = self.client.patch(reverse('v1:me'), {'pseudo': 'LEA'}, format='json')
        self.assertEqual(response.status_code, 200)

    def test_a_user_without_profile_gets_one(self):
        admin = User.objects.create_superuser('root@example.org', PASSWORD)
        self.client.force_authenticate(admin)
        data = self.client.get(reverse('v1:me')).json()
        self.assertEqual(data['pseudo'], 'root')
        self.assertTrue(data['is_staff'])

    def test_avatar_is_reencoded_as_a_square_webp(self):
        from django.core.files.uploadedfile import SimpleUploadedFile
        upload = SimpleUploadedFile('me.png', image_bytes(300, 500, 'PNG'), content_type='image/png')
        response = self.client.put(reverse('v1:me-avatar'), {'file': upload}, format='multipart')
        self.assertEqual(response.status_code, 200, response.content)
        url = response.json()['avatar_url']
        self.assertRegex(url, r'/media/avatars/[0-9a-f]{64}\.webp$')

        from django.core.files.storage import default_storage
        from PIL import Image
        with default_storage.open(Profile.objects.get(user=self.user).avatar) as stored:
            image = Image.open(stored)
            self.assertEqual((image.format, image.size), ('WEBP', (256, 256)))

        response = self.client.delete(reverse('v1:me-avatar'))
        self.assertIsNone(response.json()['avatar_url'])

    def test_avatar_must_be_a_real_image(self):
        from django.core.files.uploadedfile import SimpleUploadedFile
        upload = SimpleUploadedFile('me.png', b'<?php echo 1; ?>' * 100, content_type='image/png')
        response = self.client.put(reverse('v1:me-avatar'), {'file': upload}, format='multipart')
        self.assertEqual(response.status_code, 400)
        self.assertIsNone(Profile.objects.get(user=self.user).avatar)

    @override_settings(UPLOAD_MAX_BYTES=1000)
    def test_avatar_size_is_limited(self):
        from django.core.files.uploadedfile import SimpleUploadedFile
        upload = SimpleUploadedFile('me.jpg', image_bytes(), content_type='image/jpeg')
        response = self.client.put(reverse('v1:me-avatar'), {'file': upload}, format='multipart')
        self.assertEqual(response.status_code, 400)


class TokenSigningTests(VulubuTestCase):
    def test_verification_token_cannot_be_reused_for_another_purpose(self):
        user = make_user(verified=False)
        token = signing.dumps({'uid': user.pk, 'email': user.email})  # no salt
        response = self.client.get(reverse('accounts:verify-email', args=[token]))
        self.assertEqual(response.status_code, 400)


class TokenSchemaTests(VulubuTestCase):
    """The schema documents the token pair as the answer of a password login: the
    generated web client (web/src/api/schema.d.ts) reads `access` and `refresh`."""

    def test_login_answer_is_the_token_pair(self):
        from drf_spectacular.generators import SchemaGenerator

        schema = SchemaGenerator().get_schema(request=None, public=True)
        answer = schema['paths']['/api/v1/auth/token/']['post']['responses']['200']
        ref = answer['content']['application/json']['schema']['$ref']
        self.assertEqual(ref, '#/components/schemas/TokenPair')
        self.assertEqual(set(schema['components']['schemas']['TokenPair']['properties']), {'access', 'refresh'})
