from django.contrib.auth import get_user_model
from django.db import IntegrityError, transaction
from django.test import TestCase, override_settings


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


class LegalPagesTests(TestCase):
    """The pages the Play Store links to: public, in French or English, with the contact if set."""

    @override_settings(CONTACT_EMAIL='contact@example.org')
    def test_privacy_and_deletion_pages(self):
        from django.urls import reverse

        for name, fr, en in [('accounts:privacy', 'Politique de confidentialité', 'privacy policy'),
                             ('accounts:account-deletion', 'Supprimer son compte', 'Delete your vulubu account')]:
            url = reverse(name)
            french = self.client.get(url, {'lang': 'fr'})
            self.assertContains(french, fr)
            self.assertContains(french, 'mailto:contact@example.org')
            self.assertContains(self.client.get(url, {'lang': 'en'}), en)
            self.assertContains(self.client.get(url, HTTP_ACCEPT_LANGUAGE='fr-FR,fr;q=0.9'), fr)

    @override_settings(CONTACT_EMAIL='')
    def test_without_contact_no_mailto(self):
        from django.urls import reverse

        self.assertNotContains(self.client.get(reverse('accounts:account-deletion')), 'mailto:')
