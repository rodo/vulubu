"""CPT-5: Google sign-in. Google is never called: the token verification is mocked."""
from unittest import mock

from django.db import IntegrityError, transaction
from django.test import override_settings
from django.urls import reverse
from django.utils import timezone
from google.auth import exceptions as google_exceptions
from rest_framework_simplejwt.tokens import AccessToken

from vulubu.testing import VulubuTestCase, make_user

from .models import Profile, SocialAccount, User

CLIENT_ID = 'web-client.apps.googleusercontent.com'
VERIFY = 'accounts.services.google_id_token.verify_oauth2_token'


def claims(sub='g-123', email='Lea@Gmail.com', verified=True):
    return {'iss': 'https://accounts.google.com', 'aud': CLIENT_ID, 'sub': sub, 'email': email,
            'email_verified': verified}


@override_settings(GOOGLE_OAUTH_CLIENT_ID=CLIENT_ID)
class GoogleSignInTests(VulubuTestCase):
    url = reverse('v1:google-sign-in')

    def post(self, expected, token_claims=None, error=None, **data):
        side_effect = error if error else None
        with mock.patch(VERIFY, return_value=token_claims or claims(), side_effect=side_effect) as verify:
            response = self.client.post(self.url, {'id_token': 'token', **data}, format='json')
        self.assertEqual(response.status_code, expected, response.content)
        if expected in (200, 201):
            verify.assert_called_once()
            self.assertEqual(verify.call_args.args[0], 'token')
            self.assertEqual(verify.call_args.args[2], CLIENT_ID)  # the audience is checked
        return response.json()

    def user_id(self, body):
        return int(AccessToken(body['access'])['user_id'])

    def test_a_new_identity_needs_a_pseudo_then_creates_a_verified_account_without_password(self):
        body = self.post(400)
        self.assertEqual(body['code'], 'pseudo_required')
        self.assertFalse(User.objects.exists())
        body = self.post(201, pseudo='lea', language='en')
        self.assertTrue(body['created'])
        user = User.objects.get()
        self.assertEqual(self.user_id(body), user.pk)
        self.assertEqual(user.email, 'lea@gmail.com')
        self.assertIsNotNone(user.email_verified_at)
        self.assertIsNotNone(user.last_login)
        self.assertFalse(user.has_usable_password())
        self.assertEqual((user.profile.pseudo, user.profile.language), ('lea', 'en'))
        self.assertEqual(SocialAccount.objects.get().subject, 'g-123')

    def test_a_known_identity_logs_in_even_with_a_new_address(self):
        self.post(201, pseudo='lea')
        body = self.post(200, token_claims=claims(email='lea.new@gmail.com'), pseudo='ignored')
        self.assertFalse(body['created'])
        self.assertEqual(User.objects.count(), 1)

    def test_the_pseudo_must_be_valid_and_free(self):
        make_user('other@example.org', pseudo='Lea')
        self.assertIn('pseudo', self.post(400, pseudo='lea')['errors'])
        self.assertIn('pseudo', self.post(400, pseudo='a b')['errors'])

    def test_an_existing_verified_account_is_linked_and_keeps_its_password(self):
        user = make_user('lea@gmail.com', password='Une-phrase-longue-42')
        body = self.post(200)
        self.assertEqual(self.user_id(body), user.pk)
        user.refresh_from_db()
        self.assertTrue(user.check_password('Une-phrase-longue-42'))
        self.assertTrue(SocialAccount.objects.filter(user=user, subject='g-123').exists())

    def test_an_unverified_account_loses_the_password_of_whoever_registered_it(self):
        user = make_user('lea@gmail.com', password='Une-phrase-longue-42')
        User.objects.filter(pk=user.pk).update(email_verified_at=None)
        self.post(200)
        user.refresh_from_db()
        self.assertFalse(user.has_usable_password())
        self.assertIsNotNone(user.email_verified_at)

    def test_an_account_already_linked_to_another_google_identity_is_refused(self):
        user = make_user('lea@gmail.com')
        SocialAccount.objects.create(user=user, provider='google', subject='g-old')
        self.assertEqual(self.post(400)['code'], 'google_account_mismatch')

    def test_refused_tokens(self):
        self.assertEqual(self.post(401, error=ValueError('Token expired'))['code'], 'invalid_google_token')
        self.assertEqual(self.post(401, error=google_exceptions.GoogleAuthError('Wrong issuer'))['code'],
                         'invalid_google_token')
        self.assertEqual(self.post(400, token_claims=claims(verified=False))['code'], 'google_email_not_verified')
        self.assertEqual(self.post(400, token_claims={**claims(), 'email': ''})['code'], 'google_email_not_verified')
        self.assertFalse(User.objects.exists())

    def test_a_disabled_account_cannot_log_in(self):
        user = make_user('lea@gmail.com')
        User.objects.filter(pk=user.pk).update(is_active=False)
        self.assertEqual(self.post(401)['code'], 'account_disabled')

    @override_settings(GOOGLE_OAUTH_CLIENT_ID='')
    def test_without_client_id_google_sign_in_is_off(self):
        with mock.patch(VERIFY) as verify:
            response = self.client.post(self.url, {'id_token': 'token'}, format='json')
            empty = self.client.post(self.url, {}, format='json')
        self.assertEqual(response.status_code, 404)
        self.assertEqual(response.json()['code'], 'google_disabled')
        self.assertEqual(response.json()['detail'], 'Google sign-in is not available right now.')
        # Checked before the body: an empty request does not hide a missing configuration.
        self.assertEqual(empty.status_code, 404)
        verify.assert_not_called()

    def test_password_login_is_refused_for_a_google_account(self):
        self.post(201, pseudo='lea')
        response = self.client.post(reverse('v1:token'), {'email': 'lea@gmail.com', 'password': ''}, format='json')
        self.assertEqual(response.status_code, 400)
        response = self.client.post(reverse('v1:token'), {'email': 'lea@gmail.com', 'password': '!'}, format='json')
        self.assertEqual(response.status_code, 401)


@override_settings(GOOGLE_OAUTH_CLIENT_ID=CLIENT_ID)
class PasswordlessAccountTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.user = User.objects.create_user('lea@gmail.com', None, email_verified_at=timezone.now())
        Profile.objects.create(user=self.user, pseudo='Lea')
        self.client.force_authenticate(self.user)

    def test_me_says_there_is_no_password(self):
        self.assertFalse(self.client.get(reverse('v1:me')).json()['has_password'])

    def test_deletion_asks_the_pseudo(self):
        url = reverse('v1:me')
        response = self.client.delete(url, {'pseudo': 'someone'}, format='json')
        self.assertEqual(response.status_code, 400)
        self.assertIn('pseudo', response.json()['errors'])
        self.assertEqual(self.client.delete(url, {'password': ''}, format='json').status_code, 400)
        self.assertEqual(self.client.delete(url, {'pseudo': 'lea'}, format='json').status_code, 204)
        self.assertFalse(User.objects.exists())


class SocialAccountConstraintTests(VulubuTestCase):
    def test_one_identity_per_account_and_per_provider(self):
        a, b = make_user('aaa@example.org'), make_user('bbb@example.org')
        SocialAccount.objects.create(user=a, provider='google', subject='s1')
        with self.assertRaises(IntegrityError), transaction.atomic():
            SocialAccount.objects.create(user=b, provider='google', subject='s1')
        with self.assertRaises(IntegrityError), transaction.atomic():
            SocialAccount.objects.create(user=a, provider='google', subject='s2')
        with self.assertRaises(IntegrityError), transaction.atomic():
            SocialAccount.objects.create(user=b, provider='facebook', subject='s3')
        with self.assertRaises(IntegrityError), transaction.atomic():
            SocialAccount.objects.create(user=b, provider='google', subject='')
