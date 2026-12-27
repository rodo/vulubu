"""#37: the versions of the release app at login, kept anonymously."""
from datetime import date
from unittest import mock

from django.db import IntegrityError, transaction
from django.test import TestCase, override_settings
from django.urls import reverse

from vulubu.testing import VulubuTestCase, make_user

from . import services, versions
from .models import LoginVersion

PASSWORD = 'Une-phrase-longue-42'
HEADERS = {'HTTP_X_VULUBU_VERSION': '0.7.10', 'HTTP_X_ANDROID_SDK': '34'}
CLIENT_ID = 'web-client.apps.googleusercontent.com'
VERIFY = 'accounts.services.google_id_token.verify_oauth2_token'


class LoginVersionModelTests(TestCase):
    def test_nothing_links_a_row_to_someone(self):
        fields = {f.name for f in LoginVersion._meta.get_fields()}
        self.assertEqual(fields, {'id', 'day', 'app_version', 'android_sdk'})
        self.assertEqual(LoginVersion._meta.get_field('day').get_internal_type(), 'DateField')

    def test_the_database_refuses_malformed_values(self):
        for values in [{'app_version': '0.7'}, {'app_version': 'x.y.z'}, {'android_sdk': 0},
                       {'android_sdk': 1001}]:
            with self.subTest(values), self.assertRaises(IntegrityError), transaction.atomic():
                LoginVersion.objects.create(**values)
        LoginVersion.objects.create(app_version=None, android_sdk=None)


class ParseTests(TestCase):
    def test_app_version(self):
        self.assertEqual(versions.parse_app_version(' 0.7.10 '), '0.7.10')
        for bad in [None, '', '0.7', '0.7.10-debug', '1.2.3.4', '١.٢.٣', 'a' * 50]:
            self.assertIsNone(versions.parse_app_version(bad), bad)

    def test_android_sdk(self):
        self.assertEqual(versions.parse_android_sdk('34'), 34)
        for bad in [None, '', '14.0', '-1', '0', '1001', '٣٤', 'abc']:
            self.assertIsNone(versions.parse_android_sdk(bad), bad)


class PasswordLoginTests(VulubuTestCase):
    url = reverse('v1:token')

    def login(self, password=PASSWORD, **headers):
        return self.client.post(self.url, {'email': 'lea@example.org', 'password': password}, format='json',
                                **headers)

    def setUp(self):
        super().setUp()
        make_user()

    def test_a_login_with_the_headers_is_recorded(self):
        self.assertEqual(self.login(**HEADERS).status_code, 200)
        row = LoginVersion.objects.get()
        self.assertEqual((row.app_version, row.android_sdk), ('0.7.10', 34))

    def test_a_login_without_any_header_is_not_counted(self):
        # The admin app, debug builds and versions before 0.7.10 send nothing.
        self.assertEqual(self.login().status_code, 200)
        self.assertFalse(LoginVersion.objects.exists())

    def test_malformed_headers_never_refuse_the_login(self):
        response = self.login(HTTP_X_VULUBU_VERSION='dev', HTTP_X_ANDROID_SDK='fourteen')
        self.assertEqual(response.status_code, 200)
        row = LoginVersion.objects.get()
        self.assertEqual((row.app_version, row.android_sdk), (None, None))

    def test_a_refused_login_is_not_counted(self):
        self.assertEqual(self.login(password='wrong', **HEADERS).status_code, 401)
        self.assertFalse(LoginVersion.objects.exists())

    def test_a_token_refresh_is_not_counted(self):
        refresh = self.login().json()['refresh']
        response = self.client.post(reverse('v1:token-refresh'), {'refresh': refresh}, format='json', **HEADERS)
        self.assertEqual(response.status_code, 200)
        self.assertFalse(LoginVersion.objects.exists())


@override_settings(GOOGLE_OAUTH_CLIENT_ID=CLIENT_ID)
class GoogleLoginTests(VulubuTestCase):
    def post(self, pseudo=None, **headers):
        claims = {'iss': 'https://accounts.google.com', 'aud': CLIENT_ID, 'sub': 'g-1', 'email': 'lea@gmail.com',
                  'email_verified': True}
        with mock.patch(VERIFY, return_value=claims):
            return self.client.post(reverse('v1:google-sign-in'), {'id_token': 'token', **({'pseudo': pseudo} if pseudo else {})},
                                    format='json', **headers)

    def test_sign_up_and_log_in_are_recorded(self):
        self.assertEqual(self.post('lea', **HEADERS).status_code, 201)  # sign-up
        response = self.post(HTTP_X_ANDROID_SDK='26')
        self.assertEqual(response.status_code, 200, response.content)
        self.assertEqual(list(LoginVersion.objects.order_by('id').values_list('app_version', 'android_sdk')),
                         [('0.7.10', 34), (None, 26)])


class DashboardTests(TestCase):
    def test_logins_of_the_period_by_sdk_and_by_version(self):
        for day, app, sdk in [(date(2026, 12, 20), '0.7.10', 34), (date(2026, 12, 21), '0.7.10', 34),
                              (date(2026, 12, 21), '0.7.10', 29), (date(2026, 12, 22), None, 34),
                              (date(2026, 11, 1), '0.6.0', 26)]:  # before the period
            LoginVersion.objects.create(day=day, app_version=app, android_sdk=sdk)
        figures = services.login_versions(date(2026, 12, 21), date(2026, 12, 27))
        self.assertEqual(figures['logins'], 3)
        self.assertEqual(figures['android_sdk'], [{'value': 34, 'count': 2}, {'value': 29, 'count': 1}])
        self.assertEqual(figures['app_version'], [{'value': '0.7.10', 'count': 2}, {'value': None, 'count': 1}])
        self.assertIn('versions', services.compute('7d', today=date(2026, 12, 27)))
