from django.core.management import call_command
from django.urls import reverse

from catalog.models import Work
from vulubu.testing import VulubuTestCase


class TestDataFixtureTests(VulubuTestCase):
    """The `test_data` fixture loaded by the Gatling workflow stays usable."""

    def test_fixture_loads_and_its_account_can_log_in(self):
        call_command('loaddata', 'test_data', verbosity=0)
        self.assertEqual(sorted(Work.objects.values_list('type', flat=True)), ['book', 'film', 'series'])
        response = self.client.post(reverse('v1:token'), {
            'email': 'gatling@example.org', 'password': 'gatling-load-test',
        }, format='json')
        self.assertEqual(response.status_code, 200, response.content)
        self.client.credentials(HTTP_AUTHORIZATION=f"Bearer {response.json()['access']}")
        for work in Work.objects.all():
            with self.subTest(type=work.type):
                data = self.client.get(reverse('v1:work-detail', args=[work.pk])).json()
                self.assertTrue(data['people'])
