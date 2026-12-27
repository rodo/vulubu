"""Bibliographies API (issue #61): visibility, private fields, rights, validation."""
from django.test import override_settings
from django.urls import reverse

from accounts.services import export_data
from social.models import Block
from vulubu.client import TYPES_HEADER
from vulubu.testing import VulubuTestCase, make_user

from .models import Bibliography, BibliographyAuthor, BibliographyItem, BibliographyTag
from .tests import make_bibliography, make_work

LIST = reverse('v1:bibliography-list')
ALL_TYPES = {f'HTTP_{TYPES_HEADER.upper().replace("-", "_")}': 'book,film,series,video'}


def detail(bibliography):
    return reverse('v1:bibliography-detail', args=[bibliography.pk])


class BibliographyApiTestCase(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.me = make_user('me@example.org', pseudo='Moi')
        self.alice = make_user('alice@example.org', pseudo='Alice')
        self.client.force_authenticate(self.me)

    def as_user(self, user):
        self.client.force_authenticate(user)


class CreateAndListTests(BibliographyApiTestCase):
    def test_create(self):
        response = self.client.post(LIST, {
            'title': '  Space operas ', 'public_note': 'The classics', 'private_note': 'Add Hyperion?',
            'tags': ['SF', ' sf ', 'Long  reads'],
        }, format='json')
        self.assertEqual(response.status_code, 201, response.content)
        data = response.json()
        self.assertEqual((data['title'], data['visibility']), ('Space operas', 'private'))
        self.assertEqual(data['tags'], ['Long reads', 'SF'])
        self.assertEqual(data['private_note'], 'Add Hyperion?')
        self.assertEqual([a['pseudo'] for a in data['authors']], ['Moi'])
        self.assertEqual((data['is_author'], data['can_delete'], data['items']), (True, True, []))
        bibliography = Bibliography.objects.get()
        self.assertEqual(bibliography.created_by, self.me)
        self.assertEqual(list(bibliography.authors.all()), [self.me])

    def test_validation(self):
        for payload, field in [
            ({}, 'title'), ({'title': '   '}, 'title'), ({'title': 'x' * 201}, 'title'),
            ({'title': 't', 'public_note': 'x' * 5001}, 'public_note'),
            ({'title': 't', 'visibility': 'followers'}, 'visibility'),
            ({'title': 't', 'tags': ['x'] * 21}, 'tags'), ({'title': 't', 'tags': ['x' * 51]}, 'tags'),
            ({'title': 't', 'owner': 'Alice'}, 'owner'),
        ]:
            response = self.client.post(LIST, payload, format='json')
            self.assertEqual(response.status_code, 400, payload)
            self.assertIn(field, response.json()['errors'], payload)
        self.assertFalse(Bibliography.objects.exists())

    @override_settings(BIBLIOGRAPHIES_PER_USER_LIMIT=2)
    def test_limit_per_author(self):
        make_bibliography(self.me)
        make_bibliography(self.alice, self.me)  # co-authored ones count too
        response = self.client.post(LIST, {'title': 'Third'}, format='json')
        self.assertEqual((response.status_code, response.json()['code']), (400, 'bibliography_limit'))

    def test_my_list(self):
        old = make_bibliography(self.me, title='Old')
        shared = make_bibliography(self.alice, self.me, title='With Alice')
        make_bibliography(self.alice, title='Not mine', visibility='public')
        BibliographyItem.objects.create(bibliography=old, work=make_work(), position=0)
        BibliographyTag.objects.create(bibliography=shared, label='sf')
        Bibliography.objects.filter(pk=old.pk).update(updated_at=shared.updated_at.replace(year=2020))
        data = self.client.get(LIST).json()
        self.assertEqual([b['title'] for b in data], ['With Alice', 'Old'])
        self.assertEqual(data[0]['tags'], ['sf'])
        self.assertEqual([a['pseudo'] for a in data[0]['authors']], ['Alice', 'Moi'])
        self.assertEqual(data[1]['work_count'], 1)


class ReadTests(BibliographyApiTestCase):
    def setUp(self):
        super().setUp()
        self.public = make_bibliography(self.alice, title='Public', visibility='public',
                                        public_note='For everyone', private_note='Secret')
        BibliographyTag.objects.create(bibliography=self.public, label='sf')
        self.private = make_bibliography(self.alice, title='Private')

    def test_reader_never_gets_private_fields(self):
        data = self.client.get(detail(self.public)).json()
        self.assertEqual(data['public_note'], 'For everyone')
        self.assertNotIn('private_note', data)
        self.assertNotIn('tags', data)
        self.assertEqual((data['is_author'], data['can_delete']), (False, False))

    def test_private_is_hidden(self):
        self.assertEqual(self.client.get(detail(self.private)).status_code, 404)
        self.as_user(self.alice)
        self.assertEqual(self.client.get(detail(self.private)).status_code, 200)

    def test_block_in_either_direction_hides_it(self):
        Block.objects.create(blocker=self.me, blocked=self.alice)
        self.assertEqual(self.client.get(detail(self.public)).status_code, 404)
        Block.objects.all().delete()
        Block.objects.create(blocker=self.alice, blocked=self.me)
        self.assertEqual(self.client.get(detail(self.public)).status_code, 404)

    def test_block_with_any_coauthor_hides_it(self):
        bob = make_user('bob@example.org', pseudo='bob')
        BibliographyAuthor.objects.create(bibliography=self.public, user=bob)
        Block.objects.create(blocker=bob, blocked=self.me)
        self.assertEqual(self.client.get(detail(self.public)).status_code, 404)

    def test_only_inactive_authors_hides_it(self):
        self.alice.is_active = False
        self.alice.save()
        self.assertEqual(self.client.get(detail(self.public)).status_code, 404)

    def test_anonymous(self):
        self.client.force_authenticate(None)
        self.assertEqual(self.client.get(detail(self.public)).status_code, 401)
        self.assertEqual(self.client.get(LIST).status_code, 401)

    def test_items_in_order_and_types_the_app_knows(self):
        video, dune, alien = make_work('Talk', 'video'), make_work('Dune'), make_work('Alien', 'film')
        for position, work in enumerate([dune, video, alien]):
            BibliographyItem.objects.create(bibliography=self.public, work=work, position=position,
                                            comment=f'#{position}')
        data = self.client.get(detail(self.public), **ALL_TYPES).json()
        self.assertEqual([(i['work']['title'], i['comment']) for i in data['items']],
                         [('Dune', '#0'), ('Talk', '#1'), ('Alien', '#2')])
        legacy = self.client.get(detail(self.public)).json()  # an app older than the video type
        self.assertEqual([i['work']['title'] for i in legacy['items']], ['Dune', 'Alien'])
        self.assertEqual(legacy['work_count'], 2)

    def test_user_bibliographies(self):
        url = reverse('v1:user-bibliographies', args=['alice'])
        self.assertEqual([b['title'] for b in self.client.get(url).json()], ['Public'])
        self.assertNotIn('tags', self.client.get(url).json()[0])
        make_bibliography(self.alice, self.me, title='Ours')
        self.assertEqual({b['title'] for b in self.client.get(url).json()}, {'Public', 'Ours'})
        Block.objects.create(blocker=self.alice, blocked=self.me)
        self.assertEqual(self.client.get(url).status_code, 404)


class WriteTests(BibliographyApiTestCase):
    def setUp(self):
        super().setUp()
        self.bibliography = make_bibliography(self.me, self.alice, title='Ours')
        BibliographyTag.objects.create(bibliography=self.bibliography, label='SF')

    def test_any_author_edits(self):
        self.as_user(self.alice)
        before = Bibliography.objects.get().updated_at
        response = self.client.patch(detail(self.bibliography), {
            'visibility': 'public', 'private_note': 'Between us', 'tags': ['sf', 'classics'],
        }, format='json')
        self.assertEqual(response.status_code, 200, response.content)
        data = response.json()
        self.assertEqual((data['title'], data['visibility'], data['private_note']), ('Ours', 'public', 'Between us'))
        self.assertEqual(data['tags'], ['classics', 'sf'])  # the existing tag takes the new case
        self.assertEqual(BibliographyTag.objects.count(), 2)
        self.assertGreater(Bibliography.objects.get().updated_at, before)

    def test_tags_untouched_when_absent(self):
        self.client.patch(detail(self.bibliography), {'title': 'Renamed'}, format='json')
        self.assertEqual(list(BibliographyTag.objects.values_list('label', flat=True)), ['SF'])

    def test_reader_cannot_edit(self):
        bob = make_user('bob@example.org', pseudo='bob')
        Bibliography.objects.update(visibility='public')
        self.as_user(bob)
        response = self.client.patch(detail(self.bibliography), {'title': 'Mine now'}, format='json')
        self.assertEqual((response.status_code, response.json()['code']), (403, 'not_author'))
        self.assertEqual(self.client.delete(detail(self.bibliography)).status_code, 403)
        Bibliography.objects.update(visibility='private')
        self.assertEqual(self.client.patch(detail(self.bibliography), {'title': 'x'}, format='json').status_code, 404)

    def test_only_the_creator_deletes(self):
        self.as_user(self.alice)
        response = self.client.delete(detail(self.bibliography))
        self.assertEqual((response.status_code, response.json()['code']), (403, 'not_creator'))
        self.as_user(self.me)
        self.assertEqual(self.client.delete(detail(self.bibliography)).status_code, 204)
        self.assertFalse(Bibliography.objects.exists())

    def test_any_author_deletes_once_the_creator_is_gone(self):
        Bibliography.objects.update(created_by=None)
        self.as_user(self.alice)
        self.assertTrue(self.client.get(detail(self.bibliography)).json()['can_delete'])
        self.assertEqual(self.client.delete(detail(self.bibliography)).status_code, 204)


class ExportTests(BibliographyApiTestCase):
    def test_export_contains_my_bibliographies(self):
        bibliography = make_bibliography(self.alice, self.me, title='Ours', private_note='Between us')
        BibliographyItem.objects.create(bibliography=bibliography, work=make_work(), position=0, comment='First')
        BibliographyTag.objects.create(bibliography=bibliography, label='sf')
        make_bibliography(self.alice, title='Not mine')
        exported = export_data(self.me)['bibliographies']
        self.assertEqual(len(exported), 1)
        self.assertEqual((exported[0]['title'], exported[0]['private_note'], exported[0]['tags']),
                         ('Ours', 'Between us', ['sf']))
        self.assertEqual(exported[0]['authors'], ['Alice', 'Moi'])
        self.assertEqual([(w['title'], w['comment']) for w in exported[0]['works']], [('Dune', 'First')])
