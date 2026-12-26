from django.contrib.auth import get_user_model
from django.db import IntegrityError, transaction
from django.test import TestCase


class UserModelTests(TestCase):
    def test_create_user_logs_in_with_email(self):
        user = get_user_model().objects.create_user('lea@example.org', 'a-long-password')
        self.assertEqual(user.get_username(), 'lea@example.org')
        self.assertTrue(user.check_password('a-long-password'))
        self.assertFalse(user.is_staff)

    def test_create_superuser_is_staff(self):
        user = get_user_model().objects.create_superuser('admin@example.org', 'a-long-password')
        self.assertTrue(user.is_staff)
        self.assertTrue(user.is_superuser)

    def test_email_is_required(self):
        with self.assertRaises(ValueError):
            get_user_model().objects.create_user('', 'a-long-password')

    def test_email_is_unique_whatever_the_case(self):
        get_user_model().objects.create_user('lea@example.org', 'a-long-password')
        with self.assertRaises(IntegrityError), transaction.atomic():
            get_user_model().objects.create_user('Lea@example.org', 'a-long-password')

    def test_email_format_is_checked_by_the_database(self):
        with self.assertRaises(IntegrityError), transaction.atomic():
            get_user_model().objects.create_user('not-an-email', 'a-long-password')
