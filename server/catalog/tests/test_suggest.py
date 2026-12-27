"""Issue #76: predictive input of a show's names (OEU-16) and the nearby venue (OEU-17)."""
from django.db import IntegrityError, transaction
from django.urls import reverse

from catalog import services, tasks
from catalog.models import NameSuggestion, ShowDetails
from vulubu.testing import VulubuTestCase, make_user

from .test_shows import WITH_SHOWS, make_show, make_venue, performance_payload

SUGGEST = reverse('v1:name-suggest')
NEARBY = reverse('v1:venue-nearby')


def names(role):
    return sorted(NameSuggestion.objects.filter(role=role).values_list('name', 'uses'))


class NameFeedingTests(VulubuTestCase):
    def test_names_are_recorded_on_save_per_role(self):
        make_show(kind='theatre', playwrights=['Lorraine de Sagazan'], directors=['Lorraine de Sagazan'],
                  cast_members=['Anna Mouglalis', ' anna mouglalis '], company='La Brèche')
        self.assertEqual(names('playwright'), [('Lorraine de Sagazan', 1)])
        self.assertEqual(names('director'), [('Lorraine de Sagazan', 1)])
        self.assertEqual(names('cast'), [('Anna Mouglalis', 1)])
        self.assertEqual(names('company'), [('La Brèche', 1)])

    def test_the_first_spelling_stays_and_uses_wait_for_the_night(self):
        make_show(title='A', kind='concert', performers=['Mélissa Laveaux'])
        make_show(title='B', kind='concert', performers=['MELISSA LAVEAUX'])
        self.assertEqual(names('performer'), [('Mélissa Laveaux', 1)])
        services.recount_names()
        self.assertEqual(names('performer'), [('Mélissa Laveaux', 2)])

    def test_a_name_added_through_the_api_is_suggested_at_once(self):
        user = make_user()
        self.client.force_authenticate(user)
        venue = make_venue()
        response = self.client.post(reverse('v1:work-list'), {
            'type': 'show', 'title': 'Concert', 'details': {'kind': 'concert', 'opening_acts': ['Pomme']},
            'performances': [performance_payload(venue)]}, format='json', **WITH_SHOWS)
        self.assertEqual(response.status_code, 201, response.data)
        self.assertEqual(names('opening_act'), [('Pomme', 1)])

    def test_constraints(self):
        NameSuggestion.objects.create(role='cast', name='A', name_normalized='a')
        for values in ({'role': 'cast', 'name': 'A bis', 'name_normalized': 'a'},
                       {'role': 'actor', 'name': 'B', 'name_normalized': 'b'},
                       {'role': 'cast', 'name': '', 'name_normalized': ''},
                       {'role': 'cast', 'name': 'C', 'name_normalized': 'c', 'uses': -1}):
            with self.subTest(values=values), self.assertRaises(IntegrityError), transaction.atomic():
                NameSuggestion.objects.create(**values)


class RecountTests(VulubuTestCase):
    def test_recount_purges_and_heals(self):
        show = make_show(kind='theatre', playwrights=['Ancien'], directors=['Gardé'])
        NameSuggestion.objects.create(role='cast', name='Masqué', name_normalized='masque', hidden=True)
        # A change that bypasses save(): the dictionary is healed at night.
        ShowDetails.objects.filter(work=show).update(playwrights=['Nouveau'])
        outcome = services.recount_names()
        self.assertEqual(names('playwright'), [('Nouveau', 1)])
        self.assertEqual(names('director'), [('Gardé', 1)])
        # A hidden name no show cites stays, with 0 uses, so that it stays hidden.
        self.assertEqual(list(NameSuggestion.objects.filter(role='cast').values_list('uses', 'hidden')), [(0, True)])
        self.assertEqual((outcome['deleted'], outcome['added']), (1, 1))

    def test_hidden_survives_saves_and_recount(self):
        show = make_show(kind='concert', performers=['Injure'])
        NameSuggestion.objects.filter(name='Injure').update(hidden=True)
        details = show.show_details
        details.performers = ['Injure', 'Autre']
        details.save()
        services.recount_names()
        self.assertEqual(list(NameSuggestion.objects.filter(name='Injure').values_list('hidden', 'uses')), [(True, 1)])

    def test_nightly_task(self):
        make_show(kind='concert', performers=['A'])
        NameSuggestion.objects.update(uses=7)
        tasks.recount_names(timestamp=0)
        self.assertEqual(names('performer'), [('A', 1)])


class SuggestRouteTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.client.force_authenticate(make_user())
        for name, uses in (('Joël Pommerat', 5), ('Jean-Luc Lagarce', 2), ('Joëlle Cattino', 9), ('Wajdi Mouawad', 3)):
            NameSuggestion.objects.create(role='playwright', name=name, name_normalized=name.lower()
                                          .replace('ë', 'e').replace('-', ' '), uses=uses)
        NameSuggestion.objects.create(role='director', name='Joël Pommerat', name_normalized='joel pommerat')

    def get(self, **params):
        return self.client.get(SUGGEST, params)

    def test_accents_case_and_prefix(self):
        response = self.get(role='playwright', q='JO')
        self.assertEqual(response.status_code, 200)
        self.assertEqual({row['name'] for row in response.data}, {'Joël Pommerat', 'Joëlle Cattino'})
        response = self.get(role='playwright', q='pommérat')
        self.assertEqual(response.data[0], {'name': 'Joël Pommerat', 'uses': 5})

    def test_roles_are_separated_and_identity_never_shown(self):
        response = self.get(role='director', q='joel')
        self.assertEqual(response.data, [{'name': 'Joël Pommerat', 'uses': 1}])

    def test_hidden_names_are_never_suggested(self):
        NameSuggestion.objects.filter(name='Wajdi Mouawad').update(hidden=True)
        self.assertEqual(self.get(role='playwright', q='mouawad').data, [])

    def test_at_most_ten(self):
        for i in range(15):
            NameSuggestion.objects.create(role='cast', name=f'Marie {i}', name_normalized=f'marie {i}', uses=i)
        self.assertEqual(len(self.get(role='cast', q='marie').data), 10)

    def test_bad_requests(self):
        self.assertEqual(self.get(role='actor', q='jo').status_code, 400)
        self.assertEqual(self.get(role='playwright', q='j').status_code, 400)
        self.assertEqual(self.get(role='playwright').status_code, 400)
        self.client.force_authenticate(None)
        self.assertEqual(self.get(role='playwright', q='jo').status_code, 401)


class NearbyVenueTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.client.force_authenticate(make_user())
        # Le Quartz, Brest (29019).
        self.quartz = make_venue('Le Quartz', insee='29019', latitude=48.38868, longitude=-4.48707)
        make_venue('Sans coordonnées', insee='29019')
        make_venue('Ailleurs', city='Guipavas', insee='29075', latitude=48.38868, longitude=-4.48700)

    def get(self, **params):
        return self.client.get(NEARBY, params)

    def test_closest_within_100_m_in_the_town(self):
        response = self.get(insee='29019', lat=48.3890, lon=-4.4875)  # about 40 m away
        self.assertEqual((response.status_code, response.data['name']), (200, 'Le Quartz'))
        make_venue('Plus près', insee='29019', latitude=48.38899, longitude=-4.48749)
        self.assertEqual(self.get(insee='29019', lat=48.3890, lon=-4.4875).data['name'], 'Plus près')

    def test_none_beyond_100_m_or_in_another_town(self):
        self.assertEqual(self.get(insee='29019', lat=48.3900, lon=-4.4871).status_code, 204)  # about 145 m
        self.assertEqual(self.get(insee='29200', lat=48.38868, lon=-4.48707).status_code, 204)

    def test_bad_requests(self):
        for params in ({'lat': 48.3, 'lon': -4.4}, {'insee': '29019', 'lat': 95, 'lon': 0},
                       {'insee': 'abc', 'lat': 48.3, 'lon': -4.4}):
            with self.subTest(params=params):
                self.assertEqual(self.get(**params).status_code, 400)

    def test_distance(self):
        self.assertAlmostEqual(services.distance_meters(48.0, -4.0, 48.001, -4.0), 111.2, delta=0.5)
