"""Issue #166: my order of the kinds of works, saved on my account."""
from django.db import IntegrityError, transaction
from django.urls import reverse

from vulubu.testing import VulubuTestCase, make_user

from .models import Profile

ME = reverse('v1:me')


class WorkTypesOrderTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.me = make_user(pseudo='lea')
        self.client.force_authenticate(self.me)

    def test_null_until_chosen_then_saved_whole(self):
        self.assertIsNone(self.client.get(ME).json()['work_types_order'])
        response = self.client.patch(ME, {'work_types_order': ['series', 'book', 'series']}, format='json')
        self.assertEqual(response.status_code, 200, response.content)
        # Each type once; those left out follow, in the catalogue's order.
        expected = ['series', 'book', 'film', 'video', 'show']
        self.assertEqual(response.json()['work_types_order'], expected)
        self.assertEqual(self.client.get(ME).json()['work_types_order'], expected)

    def test_the_order_is_apart_from_the_kinds_shown(self):
        self.client.patch(ME, {'work_types': ['book', 'film']}, format='json')
        response = self.client.patch(ME, {'work_types_order': ['show', 'film']}, format='json')
        self.assertEqual(response.json()['work_types'], ['book', 'film'])
        self.assertEqual(response.json()['work_types_order'][:2], ['show', 'film'])
        # An older app saving the kinds leaves the order alone.
        response = self.client.patch(ME, {'work_types': ['book']}, format='json')
        self.assertEqual(response.json()['work_types_order'][:2], ['show', 'film'])

    def test_null_goes_back_to_the_catalogue_order_and_an_unknown_type_is_refused(self):
        self.client.patch(ME, {'work_types_order': ['video']}, format='json')
        self.assertIsNone(self.client.patch(ME, {'work_types_order': None}, format='json').json()['work_types_order'])
        self.assertEqual(self.client.patch(ME, {'work_types_order': ['comic']}, format='json').status_code, 400)

    def test_the_database_refuses_an_unknown_type_or_a_duplicate(self):
        for wrong in (['comic'], ['book', 'film', 'book']):
            with self.assertRaises(IntegrityError), transaction.atomic():
                Profile.objects.filter(user=self.me).update(work_types_order=wrong)
        Profile.objects.filter(user=self.me).update(work_types_order=['film', 'book'])

    def test_my_export_has_my_order(self):
        self.client.patch(ME, {'work_types_order': ['film']}, format='json')
        exported = self.client.get(reverse('v1:me-export')).json()['account']['work_types_order']
        self.assertEqual(exported[0], 'film')
