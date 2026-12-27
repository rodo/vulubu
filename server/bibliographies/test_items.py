"""Works in a bibliography (issue #62): add, comment, remove, reorder, and where a work already is."""
import threading
import uuid

from django.db import connection
from django.test import TransactionTestCase
from django.urls import reverse

from vulubu.testing import make_user

from . import services
from .models import Bibliography, BibliographyItem
from .test_api import ALL_TYPES, BibliographyApiTestCase
from .tests import make_bibliography, make_work


def items_url(bibliography):
    return reverse('v1:bibliography-items', args=[bibliography.pk])


def item_url(bibliography, work):
    return reverse('v1:bibliography-item', args=[bibliography.pk, work.pk])


def order_url(bibliography):
    return reverse('v1:bibliography-items-order', args=[bibliography.pk])


class ItemApiTests(BibliographyApiTestCase):
    def setUp(self):
        super().setUp()
        self.bibliography = make_bibliography(self.me, self.alice, title='Ours')
        self.dune, self.alien, self.talk = make_work('Dune'), make_work('Alien', 'film'), make_work('Talk', 'video')

    def add(self, work, **extra):
        return self.client.post(items_url(self.bibliography), {'work_id': str(work.pk), **extra}, format='json',
                                **ALL_TYPES)

    def titles(self, response):
        self.assertIn(response.status_code, (200, 201), response.content)
        return [(i['work']['title'], i['position']) for i in response.json()['items']]

    def test_add_appends_any_type(self):
        self.add(self.dune)
        self.add(self.talk, comment='A great talk')
        response = self.add(self.alien)
        self.assertEqual(response.status_code, 201)
        self.assertEqual(self.titles(response), [('Dune', 0), ('Talk', 1), ('Alien', 2)])
        self.assertEqual(response.json()['items'][1]['comment'], 'A great talk')
        self.assertEqual(BibliographyItem.objects.get(work=self.dune).added_by, self.me)

    def test_add_bumps_updated_at(self):
        before = Bibliography.objects.get().updated_at
        self.add(self.dune)
        self.assertGreater(Bibliography.objects.get().updated_at, before)

    def test_add_twice_is_a_conflict(self):
        self.add(self.dune)
        response = self.add(self.dune)
        self.assertEqual((response.status_code, response.json()['code']), (409, 'already_there'))

    def test_add_validation(self):
        response = self.client.post(items_url(self.bibliography), {'work_id': str(uuid.uuid4())}, format='json')
        self.assertEqual(response.status_code, 400)
        self.assertIn('work_id', response.json()['errors'])
        response = self.add(self.dune, comment='x' * 1001)
        self.assertIn('comment', response.json()['errors'])
        self.assertEqual(self.client.post(items_url(self.bibliography), {}, format='json').status_code, 400)

    def test_full(self):
        BibliographyItem.objects.bulk_create(
            BibliographyItem(bibliography=self.bibliography, work=make_work(f'Book {n}'), position=n)
            for n in range(Bibliography.MAX_ITEMS))
        response = self.add(self.dune)
        self.assertEqual((response.status_code, response.json()['code']), (400, 'bibliography_full'))

    def test_comment(self):
        self.add(self.dune)
        response = self.client.patch(item_url(self.bibliography, self.dune), {'comment': 'Start here'}, format='json')
        self.assertEqual(response.status_code, 200, response.content)
        self.assertEqual(response.json()['items'][0]['comment'], 'Start here')
        missing = self.client.patch(item_url(self.bibliography, self.alien), {'comment': 'x'}, format='json')
        self.assertEqual(missing.status_code, 404)

    def test_remove_compacts_positions(self):
        for work in (self.dune, self.talk, self.alien):
            self.add(work)
        response = self.client.delete(item_url(self.bibliography, self.dune), **ALL_TYPES)
        self.assertEqual(self.titles(response), [('Talk', 0), ('Alien', 1)])
        self.assertEqual(self.client.delete(item_url(self.bibliography, self.dune)).status_code, 404)

    def test_reorder(self):
        for work in (self.dune, self.talk, self.alien):
            self.add(work)
        order = [str(w.pk) for w in (self.alien, self.dune, self.talk)]
        response = self.client.put(order_url(self.bibliography), {'work_ids': order}, format='json', **ALL_TYPES)
        self.assertEqual(self.titles(response), [('Alien', 0), ('Dune', 1), ('Talk', 2)])

    def test_reorder_must_list_every_work_once(self):
        self.add(self.dune)
        self.add(self.alien)
        dune, alien, talk = str(self.dune.pk), str(self.alien.pk), str(self.talk.pk)
        for work_ids in ([dune], [dune, alien, talk], [dune, dune], [alien, alien, dune]):
            response = self.client.put(order_url(self.bibliography), {'work_ids': work_ids}, format='json')
            self.assertEqual((response.status_code, response.json()['code']), (400, 'invalid'), work_ids)
            self.assertIn('work_ids', response.json()['errors'])
        self.assertEqual(list(self.bibliography.items.values_list('work__title', flat=True)), ['Dune', 'Alien'])

    def test_only_authors_write(self):
        bob = make_user('bob@example.org', pseudo='bob')
        self.add(self.dune)
        Bibliography.objects.update(visibility='public')
        self.as_user(bob)
        for response in (self.add(self.alien),
                         self.client.patch(item_url(self.bibliography, self.dune), {'comment': 'x'}, format='json'),
                         self.client.delete(item_url(self.bibliography, self.dune)),
                         self.client.put(order_url(self.bibliography), {'work_ids': [str(self.dune.pk)]},
                                         format='json')):
            self.assertEqual((response.status_code, response.json()['code']), (403, 'not_author'))
        Bibliography.objects.update(visibility='private')
        self.assertEqual(self.add(self.alien).status_code, 404)
        self.as_user(self.alice)  # any co-author
        self.assertEqual(self.add(self.alien).status_code, 201)

    def test_where_a_work_already_is(self):
        other = make_bibliography(self.me, title='Mine alone')
        self.add(self.talk)
        url = reverse('v1:bibliography-list')
        data = self.client.get(url, {'work': str(self.talk.pk)}, **ALL_TYPES).json()
        self.assertEqual({b['title']: b['contains_work'] for b in data}, {'Ours': True, 'Mine alone': False})
        self.assertNotIn('contains_work', self.client.get(url).json()[0])
        self.assertEqual(self.client.get(url, {'work': str(self.talk.pk)}).status_code, 404)  # older app
        self.assertEqual(self.client.get(url, {'work': 'nope'}).status_code, 404)
        self.assertEqual(self.client.get(url, {'work': str(uuid.uuid4())}).status_code, 404)
        self.assertTrue(other)


class ConcurrentItemTests(TransactionTestCase):
    """Real transactions: two writers on one bibliography never collide on a position."""

    def setUp(self):
        self.me = make_user('me@example.org', pseudo='Moi')
        self.bibliography = make_bibliography(self.me)

    def run_in_threads(self, *targets):
        errors = []

        def run(target):
            try:
                target()
            except Exception as e:  # noqa: BLE001  (reported by the test)
                errors.append(e)
            finally:
                connection.close()

        threads = [threading.Thread(target=run, args=(t,)) for t in targets]
        for thread in threads:
            thread.start()
        for thread in threads:
            thread.join()
        return errors

    def test_concurrent_adds_get_distinct_positions(self):
        works = [make_work(f'Book {n}') for n in range(4)]
        errors = self.run_in_threads(*(lambda w=w: services.add_item(self.me, self.bibliography, w) for w in works))
        self.assertEqual(errors, [])
        self.assertEqual(sorted(self.bibliography.items.values_list('position', flat=True)), [0, 1, 2, 3])

    def test_concurrent_reorders_leave_a_valid_order(self):
        works = [make_work(f'Book {n}') for n in range(3)]
        for work in works:
            services.add_item(self.me, self.bibliography, work)
        ids = [w.pk for w in works]
        errors = self.run_in_threads(lambda: services.reorder(self.bibliography, ids[::-1]),
                                     lambda: services.reorder(self.bibliography, ids[1:] + ids[:1]))
        self.assertEqual(errors, [])
        self.assertEqual(sorted(self.bibliography.items.values_list('position', flat=True)), [0, 1, 2])
