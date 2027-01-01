"""FIC-8 (issue #160): one of my books lent to a friend, until I get it back.

Loans travel with their entry (`loans` in PUT entries/{id}/ and in the sync), like tags.
"""
import uuid
from datetime import date, timedelta

from django.db import IntegrityError, transaction
from django.urls import reverse

from social.models import Block, Friendship
from vulubu.testing import VulubuTestCase, make_user

from .models import Entry, Loan
from .tests import SYNC, body, entry_url, make_work

TODAY = date.today()


def loan(borrower='ana', lent_on=TODAY, returned_on=None, loan_id=None):
    return {'id': str(loan_id or uuid.uuid4()), 'borrower': borrower, 'lent_on': str(lent_on),
            'returned_on': str(returned_on) if returned_on else None}


class LoanTests(VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.me = make_user(pseudo='lea')
        self.ana = make_user('ana@example.org', pseudo='ana')
        self.max = make_user('max@example.org', pseudo='max')
        Friendship.objects.create(**Friendship.pair(self.me, self.ana))
        self.client.force_authenticate(self.me)
        self.book = make_work()
        self.entry_id = str(uuid.uuid4())

    def put(self, *loans, work=None):
        return self.client.put(entry_url(self.entry_id), body(work or self.book, loans=list(loans)), format='json')

    def test_lend_a_book_to_a_friend_then_get_it_back(self):
        lent = loan()
        response = self.put(lent)
        self.assertEqual(response.status_code, 201, response.json())
        self.assertEqual(response.json()['loans'], [{
            'id': lent['id'], 'borrower': {'pseudo': 'ana', 'avatar_url': None},
            'lent_on': str(TODAY), 'returned_on': None,
        }])
        back = {**lent, 'returned_on': str(TODAY)}
        self.assertEqual(self.put(back).json()['loans'][0]['returned_on'], str(TODAY))
        # The sync brings them to my other devices.
        synced = self.client.get(SYNC).json()['results'][0]
        self.assertEqual([item['id'] for item in synced['loans']], [lent['id']])

    def test_without_loans_an_older_app_keeps_them(self):
        self.put(loan())
        response = self.client.put(entry_url(self.entry_id), body(self.book, rating_personal=5), format='json')
        self.assertEqual(len(response.json()['loans']), 1)

    def test_only_to_a_friend_and_only_a_book(self):
        for pseudo in ('max', 'lea', 'nobody', None):
            response = self.put(loan(borrower=pseudo))
            self.assertEqual(response.status_code, 400, pseudo)
            self.assertEqual(response.json()['errors']['loans'], ['A book is only lent to a friend.'])
        self.assertFalse(Loan.objects.exists())
        self.entry_id = str(uuid.uuid4())
        # Lent and back offline, before the friendship ended: history, accepted.
        past = self.put(loan(borrower='max', lent_on=TODAY - timedelta(days=3), returned_on=TODAY))
        self.assertEqual(past.status_code, 201, past.json())
        film = self.put(loan(), work=make_work('film', 'Alien'))
        self.assertEqual(film.status_code, 400)
        self.assertIn('loans', film.json()['errors'])

    def test_dates_are_not_in_the_future_and_the_return_after_the_loan(self):
        self.assertEqual(self.put(loan(lent_on=TODAY + timedelta(days=3))).status_code, 400)
        early = loan(lent_on=TODAY, returned_on=TODAY - timedelta(days=1))
        self.assertEqual(self.put(early).status_code, 400)

    def test_borrower_loan_date_and_return_never_change(self):
        lent = loan(lent_on=TODAY - timedelta(days=5))
        self.put(lent)
        self.put({**lent, 'returned_on': str(TODAY - timedelta(days=1))})
        # A stale device sends it again, still lent, to someone else, on another day.
        stale = {**lent, 'borrower': 'max', 'lent_on': str(TODAY), 'returned_on': None}
        saved = self.put(stale).json()['loans'][0]
        self.assertEqual(saved['borrower']['pseudo'], 'ana')
        self.assertEqual(saved['lent_on'], str(TODAY - timedelta(days=5)))
        self.assertEqual(saved['returned_on'], str(TODAY - timedelta(days=1)))

    def test_a_new_loan_closes_the_one_still_open_and_the_history_stays(self):
        first = loan(lent_on=TODAY - timedelta(days=10))
        self.put(first)
        Friendship.objects.create(**Friendship.pair(self.me, self.max))
        second = loan(borrower='max')
        loans = self.put(first, second).json()['loans']
        # The latest first; the first loan ended when the book was lent again.
        self.assertEqual([item['id'] for item in loans], [second['id'], first['id']])
        self.assertEqual(loans[1]['returned_on'], str(TODAY))
        self.assertIsNone(loans[0]['returned_on'])

    def test_the_loan_stays_after_the_friendship_a_block_or_the_borrowers_deletion(self):
        lent = loan()
        self.put(lent)
        Friendship.objects.all().delete()
        Block.objects.create(blocker=self.ana, blocked=self.me)
        self.assertEqual(self.put(lent).json()['loans'][0]['borrower']['pseudo'], 'ana')
        self.ana.delete()
        saved = self.client.get(entry_url(self.entry_id)).json()['loans'][0]
        self.assertEqual((saved['id'], saved['borrower'], saved['returned_on']), (lent['id'], None, None))
        # Getting it back still works.
        back = self.put({**lent, 'borrower': None, 'returned_on': str(TODAY)}).json()['loans'][0]
        self.assertEqual(back['returned_on'], str(TODAY))

    def test_a_loan_id_of_another_entry_is_refused(self):
        lent = loan()
        self.put(lent)
        self.entry_id = str(uuid.uuid4())
        response = self.put(lent)
        self.assertEqual(response.status_code, 400)
        self.assertEqual(response.json()['errors']['loans'], ['This loan belongs to another entry.'])
        self.assertFalse(Entry.objects.filter(pk=self.entry_id).exists())

    def test_only_the_lender_sees_the_loan(self):
        self.client.put(entry_url(self.entry_id), body(self.book, visibility='public', loans=[loan()]),
                        format='json')
        self.client.force_authenticate(self.ana)
        shared = self.client.get(reverse('v1:shared-entry', args=[self.entry_id])).json()
        self.assertNotIn('loans', shared)
        self.assertNotIn('loans', str(self.client.get(reverse('v1:me-export')).json()['entries']))

    def test_my_export_has_my_loans(self):
        self.put(loan())
        exported = self.client.get(reverse('v1:me-export')).json()['entries'][0]['loans']
        self.assertEqual(exported, [{'borrower': 'ana', 'lent_on': str(TODAY), 'returned_on': None}])

    def test_the_database_keeps_one_open_loan_and_a_return_after_the_loan(self):
        self.put(loan())
        entry = Entry.objects.get(pk=self.entry_id)
        with transaction.atomic(), self.assertRaises(IntegrityError):
            Loan.objects.create(id=uuid.uuid4(), entry=entry, work=self.book, borrower=self.ana, lent_on=TODAY)
        with transaction.atomic(), self.assertRaises(IntegrityError):
            Loan.objects.create(id=uuid.uuid4(), entry=entry, work=self.book, borrower=self.ana, lent_on=TODAY,
                                returned_on=TODAY - timedelta(days=1))
