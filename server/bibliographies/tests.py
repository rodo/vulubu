"""Bibliographies: database constraints and the lifecycle of authors (docs/data-model.md § 12)."""
from django.db import IntegrityError, connection, transaction
from django.test import TestCase

from accounts.services import delete_account
from catalog.models import Work
from vulubu.testing import make_user

from .models import Bibliography, BibliographyAuthor, BibliographyItem, BibliographyTag


def make_work(title='Dune', work_type='book'):
    return Work.objects.create(type=work_type, title=title, source='manual')


def make_bibliography(*authors, title='Space operas', **extra):
    bibliography = Bibliography.objects.create(title=title, created_by=authors[0] if authors else None, **extra)
    for user in authors:
        BibliographyAuthor.objects.create(bibliography=bibliography, user=user)
    return bibliography


class BibliographyConstraintTests(TestCase):
    def setUp(self):
        self.me = make_user('me@example.org', pseudo='Moi')

    def assert_refused(self, **fields):
        with self.assertRaises(IntegrityError), transaction.atomic():
            Bibliography.objects.create(created_by=self.me, **fields)

    def test_defaults(self):
        bibliography = make_bibliography(self.me)
        bibliography.refresh_from_db()
        self.assertEqual(bibliography.visibility, 'private')
        self.assertEqual((bibliography.public_note, bibliography.private_note), ('', ''))
        self.assertIsNotNone(bibliography.updated_at)

    def test_title_length(self):
        self.assert_refused(title='')
        self.assert_refused(title='x' * 201)
        make_bibliography(self.me, title='x' * 200)

    def test_note_length(self):
        self.assert_refused(title='t', public_note='x' * 5001)
        self.assert_refused(title='t', private_note='x' * 5001)

    def test_visibility_has_no_followers_level(self):
        self.assert_refused(title='t', visibility='followers')
        make_bibliography(self.me, visibility='public')

    def test_author_unique(self):
        bibliography = make_bibliography(self.me)
        with self.assertRaises(IntegrityError), transaction.atomic():
            BibliographyAuthor.objects.create(bibliography=bibliography, user=self.me)


class BibliographyItemTests(TestCase):
    def setUp(self):
        self.me = make_user('me@example.org', pseudo='Moi')
        self.bibliography = make_bibliography(self.me)
        self.dune, self.alien = make_work('Dune'), make_work('Alien', 'film')

    def add(self, work, position, **extra):
        return BibliographyItem.objects.create(bibliography=self.bibliography, work=work, position=position,
                                               added_by=self.me, **extra)

    @staticmethod
    def check_deferred_constraints():
        with connection.cursor() as cursor:
            cursor.execute('SET CONSTRAINTS bibliographies_item_position_uniq IMMEDIATE')
            cursor.execute('SET CONSTRAINTS bibliographies_item_position_uniq DEFERRED')

    def test_any_work_type_in_order(self):
        video = make_work('Talk', 'video')
        self.add(self.alien, 1)
        self.add(self.dune, 0, comment='Where it all began')
        self.add(video, 2)
        self.assertEqual([i.work.title for i in self.bibliography.items.select_related('work')],
                         ['Dune', 'Alien', 'Talk'])
        self.assertEqual(self.bibliography.items.first().comment, 'Where it all began')

    def test_work_once(self):
        self.add(self.dune, 0)
        with self.assertRaises(IntegrityError), transaction.atomic():
            self.add(self.dune, 1)

    def test_position_unique_but_swappable_in_a_transaction(self):
        self.add(self.dune, 0)
        self.add(self.alien, 1)
        # Deferred: checked at commit, which a TestCase never reaches; SET CONSTRAINTS checks it now.
        with self.assertRaises(IntegrityError), transaction.atomic():
            BibliographyItem.objects.filter(work=self.alien).update(position=0)
            self.check_deferred_constraints()
        with transaction.atomic():
            BibliographyItem.objects.filter(work=self.alien).update(position=0)
            BibliographyItem.objects.filter(work=self.dune).update(position=1)
            self.check_deferred_constraints()
        self.assertEqual([i.work_id for i in self.bibliography.items.all()], [self.alien.pk, self.dune.pk])

    def test_position_range_caps_the_size(self):
        self.add(self.dune, Bibliography.MAX_ITEMS - 1)
        for position in (-1, Bibliography.MAX_ITEMS):
            with self.assertRaises(IntegrityError), transaction.atomic():
                self.add(self.alien, position)

    def test_comment_length(self):
        self.add(self.dune, 0, comment='x' * 1000)
        with self.assertRaises(IntegrityError), transaction.atomic():
            self.add(self.alien, 1, comment='x' * 1001)

    def test_deleting_a_work_removes_it_from_bibliographies(self):
        self.add(self.dune, 0)
        self.dune.delete()
        self.assertFalse(self.bibliography.items.exists())
        self.assertTrue(Bibliography.objects.filter(pk=self.bibliography.pk).exists())


class BibliographyTagTests(TestCase):
    def setUp(self):
        self.me = make_user('me@example.org', pseudo='Moi')
        self.bibliography = make_bibliography(self.me)

    def test_label_unique_per_bibliography_ignoring_case(self):
        BibliographyTag.objects.create(bibliography=self.bibliography, label='SF')
        with self.assertRaises(IntegrityError), transaction.atomic():
            BibliographyTag.objects.create(bibliography=self.bibliography, label='sf')
        BibliographyTag.objects.create(bibliography=make_bibliography(self.me), label='sf')

    def test_label_length(self):
        for label in ('', 'x' * 51):
            with self.assertRaises(IntegrityError), transaction.atomic():
                BibliographyTag.objects.create(bibliography=self.bibliography, label=label)


class BibliographyLifecycleTests(TestCase):
    def setUp(self):
        self.me, self.alice = make_user('me@example.org', pseudo='Moi'), make_user('alice@example.org', pseudo='Alice')
        self.work = make_work()

    def fill(self, bibliography):
        BibliographyItem.objects.create(bibliography=bibliography, work=self.work, position=0, added_by=self.me)
        BibliographyTag.objects.create(bibliography=bibliography, label='sf')

    def test_deleted_with_its_last_author(self):
        bibliography = make_bibliography(self.me)
        self.fill(bibliography)
        delete_account(self.me)
        self.assertFalse(Bibliography.objects.filter(pk=bibliography.pk).exists())
        self.assertFalse(BibliographyItem.objects.exists())
        self.assertFalse(BibliographyTag.objects.exists())
        self.assertTrue(Work.objects.filter(pk=self.work.pk).exists())

    def test_kept_by_the_remaining_authors(self):
        bibliography = make_bibliography(self.me, self.alice)
        self.fill(bibliography)
        delete_account(self.me)
        bibliography.refresh_from_db()
        self.assertIsNone(bibliography.created_by)
        self.assertEqual(list(bibliography.authors.all()), [self.alice])
        item = bibliography.items.get()
        self.assertIsNone(item.added_by)

    def test_last_author_leaving_deletes_it(self):
        bibliography = make_bibliography(self.me, self.alice)
        BibliographyAuthor.objects.filter(bibliography=bibliography, user=self.alice).delete()
        self.assertTrue(Bibliography.objects.filter(pk=bibliography.pk).exists())
        BibliographyAuthor.objects.filter(bibliography=bibliography, user=self.me).delete()
        self.assertFalse(Bibliography.objects.filter(pk=bibliography.pk).exists())

    def test_deleting_the_bibliography(self):
        bibliography = make_bibliography(self.me, self.alice)
        self.fill(bibliography)
        bibliography.delete()
        self.assertFalse(Bibliography.objects.exists())
        self.assertFalse(BibliographyAuthor.objects.exists())
        self.assertFalse(BibliographyItem.objects.exists())
        self.assertEqual(Bibliography.objects.filter(authors=self.me).count(), 0)
