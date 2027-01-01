"""Issue #170: the borrower sees the books their friends lent them (GET me/borrowed/)."""
import uuid
from datetime import date, timedelta

from django.db import connection
from django.test.utils import CaptureQueriesContext
from django.urls import reverse

from accounts.services import delete_account
from social.models import Block, Friendship
from vulubu.testing import VulubuTestCase, make_user

from .models import Entry, Loan
from .test_loans import loan
from .tests import body, entry_url, make_work

TODAY = date.today()
BORROWED = reverse('v1:me-borrowed')


class BorrowedTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.lea = make_user(pseudo='lea')
        self.ana = make_user('ana@example.org', pseudo='ana')
        Friendship.objects.create(**Friendship.pair(self.lea, self.ana))
        self.book = make_work()
        self.lea_entry = str(uuid.uuid4())

    def lend(self, *loans, entry_id=None, work=None):
        self.client.force_authenticate(self.lea)
        response = self.client.put(entry_url(entry_id or self.lea_entry), body(work or self.book, loans=list(loans)),
                                   format='json')
        self.assertIn(response.status_code, (200, 201), response.json())

    def borrowed(self):
        self.client.force_authenticate(self.ana)
        response = self.client.get(BORROWED)
        self.assertEqual(response.status_code, 200)
        return response.json()

    def test_the_borrower_sees_the_loan_and_its_return(self):
        lent = loan()
        self.lend(lent)
        [item] = self.borrowed()
        self.assertEqual(item['id'], lent['id'])
        self.assertEqual(item['lender'], {'pseudo': 'lea', 'avatar_url': None})
        self.assertEqual((item['work']['id'], item['work']['title']), (str(self.book.pk), 'Dune'))
        self.assertEqual((item['entry_id'], item['lent_on'], item['returned_on']), (None, str(TODAY), None))
        self.lend({**lent, 'returned_on': str(TODAY)})
        self.assertEqual(self.borrowed()[0]['returned_on'], str(TODAY))

    def test_my_entry_of_the_book_is_given(self):
        self.lend(loan())
        mine = str(uuid.uuid4())
        self.client.force_authenticate(self.ana)
        self.client.put(entry_url(mine), body(self.book, status='planned', finished_on=None), format='json')
        self.assertEqual(self.borrowed()[0]['entry_id'], mine)
        self.client.delete(entry_url(mine))
        self.assertIsNone(self.borrowed()[0]['entry_id'])

    def test_current_loans_first_then_the_returned_ones_latest_first(self):
        old = loan(lent_on=TODAY - timedelta(days=30), returned_on=TODAY - timedelta(days=20))
        recent = loan(lent_on=TODAY - timedelta(days=10), returned_on=TODAY - timedelta(days=5))
        self.lend(old, recent)
        current = loan(lent_on=TODAY - timedelta(days=40))
        self.lend(current, entry_id=str(uuid.uuid4()), work=make_work(title='Solaris'))
        self.assertEqual([item['id'] for item in self.borrowed()], [current['id'], recent['id'], old['id']])

    def test_only_the_borrower_sees_it(self):
        self.lend(loan())
        other = make_user('max@example.org', pseudo='max')
        self.client.force_authenticate(other)
        self.assertEqual(self.client.get(BORROWED).json(), [])
        self.client.force_authenticate(self.lea)
        self.assertEqual(self.client.get(BORROWED).json(), [])

    def test_it_stays_after_the_friendship_and_a_block(self):
        self.lend(loan())
        Friendship.objects.all().delete()
        Block.objects.create(blocker=self.lea, blocked=self.ana)
        self.assertEqual(len(self.borrowed()), 1)

    def test_an_entry_the_lender_deleted_takes_its_loans_away(self):
        self.lend(loan())
        self.client.force_authenticate(self.lea)
        self.client.delete(entry_url(self.lea_entry))
        self.assertEqual(self.borrowed(), [])

    def test_the_lenders_deletion_leaves_a_deleted_account(self):
        lent = loan()
        self.lend(lent)
        delete_account(self.lea)
        [item] = self.borrowed()
        self.assertEqual((item['id'], item['lender'], item['returned_on']), (lent['id'], None, None))
        self.assertEqual(item['work']['title'], 'Dune')
        # Gone for both: nobody sees it any more.
        delete_account(self.ana)
        self.assertFalse(Loan.objects.exists())

    def test_the_borrowers_deletion_then_the_lenders_leaves_nothing(self):
        self.lend(loan())
        delete_account(self.ana)
        self.assertEqual(Loan.objects.get().borrower, None)
        delete_account(self.lea)
        self.assertFalse(Loan.objects.exists())
        self.assertFalse(Entry.objects.exists())

    def test_my_export_has_the_books_lent_to_me(self):
        self.lend(loan())
        self.borrowed()  # signs ana in
        exported = self.client.get(reverse('v1:me-export')).json()['borrowed']
        self.assertEqual(exported, [{'work': {'id': str(self.book.pk), 'title': 'Dune', 'year': None},
                                     'lender': 'lea', 'lent_on': str(TODAY), 'returned_on': None}])

    def test_the_query_count_does_not_grow_with_the_loans(self):
        def queries():
            self.client.force_authenticate(self.ana)
            with CaptureQueriesContext(connection) as context:
                self.client.get(BORROWED)
            return len(context.captured_queries)

        self.lend(loan())
        one = queries()
        for title in ('Solaris', 'Ubik'):
            self.lend(loan(), entry_id=str(uuid.uuid4()), work=make_work(title=title))
        self.assertEqual(queries(), one)
