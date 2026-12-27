"""Issue #39: the publisher and the collection of a book."""
import uuid

from django.urls import reverse

from catalog.models import BookDetails, Work
from entries.models import Entry
from social.models import Report
from vulubu.testing import make_user

from .test_api import CatalogApiTestCase, detail_url as detail


def book(publisher=None, collection=None, work_type='book'):
    work = Work.objects.create(type=work_type, title='Les Années', source='openlibrary')
    if work_type == 'book':
        BookDetails.objects.create(work=work, publisher=publisher, collection=collection)
    return work


class ManualCreationTests(CatalogApiTestCase):
    def test_a_manual_book_carries_its_publisher_and_collection(self):
        created = self.create({'type': 'book', 'title': 'Mon carnet',
                               'details': {'publisher': 'Gallimard', 'collection': 'Folio'}})
        self.assertEqual((created['details']['publisher'], created['details']['collection']), ('Gallimard', 'Folio'))
        shown = self.client.get(detail(created['id'])).json()
        self.assertEqual((shown['details']['publisher'], shown['details']['collection']), ('Gallimard', 'Folio'))

    def test_length(self):
        for name in ('publisher', 'collection'):
            with self.subTest(name):
                body = self.create({'type': 'book', 'title': 'Trop long', 'details': {name: 'x' * 201}}, 400)
                self.assertIn(name, body['errors']['details'])


class FillTests(CatalogApiTestCase):
    def mine(self, work, user=None, deleted=False):
        from django.utils import timezone
        return Entry.objects.create(id=uuid.uuid4(), user=user or self.user, work=work, work_type=work.type,
                                    status='planned', deleted_at=timezone.now() if deleted else None)

    def patch(self, work, details, expected=200):
        response = self.client.patch(detail(work.pk), {'details': details}, format='json')
        self.assertEqual(response.status_code, expected, response.content)
        return response.json()

    def test_a_reader_fills_what_is_missing(self):
        work = book(publisher='Gallimard')
        self.mine(work)
        body = self.patch(work, {'publisher': 'Gallimard', 'collection': '  Folio  '})
        self.assertEqual((body['details']['publisher'], body['details']['collection']), ('Gallimard', 'Folio'))
        work.book_details.refresh_from_db()
        self.assertEqual(work.book_details.collection, 'Folio')

    def test_a_reader_never_replaces_nor_clears(self):
        work = book(publisher='Gallimard')
        self.mine(work)
        body = self.patch(work, {'publisher': 'Folio'}, 400)
        self.assertEqual(body['code'], 'already_set')
        self.assertIn('publisher', body['detail'])
        self.patch(work, {'publisher': ''})  # ignored, not cleared
        work.book_details.refresh_from_db()
        self.assertEqual(work.book_details.publisher, 'Gallimard')

    def test_staff_replace_and_clear(self):
        work = book(publisher='Gallimard', collection='Folio')
        self.user.is_staff = True
        self.user.save()
        self.patch(work, {'publisher': 'Stock', 'collection': None})
        work.book_details.refresh_from_db()
        self.assertEqual((work.book_details.publisher, work.book_details.collection), ('Stock', None))

    def test_only_for_a_book_in_my_list(self):
        work = book()
        self.assertEqual(self.patch(work, {'publisher': 'Gallimard'}, 403)['code'], 'permission_denied')
        self.mine(work, deleted=True)
        self.patch(work, {'publisher': 'Gallimard'}, 403)
        self.mine(work, user=make_user('other@example.org'))
        self.patch(work, {'publisher': 'Gallimard'}, 403)

    def test_a_book_without_details_row(self):
        work = Work.objects.create(type='book', title='Nu', source='manual')
        self.mine(work)
        self.patch(work, {'publisher': 'Minuit'})
        self.assertEqual(BookDetails.objects.get(work=work).publisher, 'Minuit')

    def test_invalid_requests(self):
        work = book()
        self.mine(work)
        self.patch(work, {}, 400)
        self.patch(work, {'publisher': 'x' * 201}, 400)
        self.patch(work, {'authors': ['Moi']}, 400)
        film = book(work_type='film')
        self.mine(film)
        self.assertEqual(self.patch(film, {'publisher': 'Gallimard'}, 400)['code'], 'not_a_book')
        response = self.client.patch(detail(uuid.uuid4()), {'details': {'publisher': 'X'}}, format='json')
        self.assertEqual(response.status_code, 404)


class ReportWorkTests(CatalogApiTestCase):
    def test_report_a_wrong_publisher(self):
        work = book(publisher='Galimard')
        response = self.client.post(reverse('v1:reports'), {'work_id': str(work.pk), 'reason': 'wrong_info',
                                                            'comment': 'Gallimard'}, format='json')
        self.assertEqual(response.status_code, 201, response.content)
        report = Report.objects.get()
        self.assertEqual((report.target_work, report.reason), (work, 'wrong_info'))
        response = self.client.post(reverse('v1:reports'), {'work_id': str(uuid.uuid4()), 'reason': 'other'},
                                    format='json')
        self.assertEqual(response.status_code, 404)
