"""Issue #126: share a work outside vulubu through a public link (`/s/<token>/`)."""
import uuid
from datetime import timedelta

from django.db import IntegrityError, transaction
from django.test import override_settings
from django.urls import reverse
from django.utils import timezone

from catalog.models import BookDetails, FilmDetails
from entries.models import Entry

from . import services, sharing
from .models import ShareLink
from .tests import SocialTestCase, make_entry, make_work


def share_url(pk):
    return reverse('v1:entry-share', args=[pk])


def page_url(token):
    return reverse('share-page', args=[token])


@override_settings(SITE_URL='https://vulubu.test')
class SharingTestCase(SocialTestCase):
    def setUp(self):
        super().setUp()
        BookDetails.objects.create(work=self.work, authors=['Frank Herbert'], publisher='Chilton',
                                   isbn13='9782266320481')
        self.work.year = 1965
        self.work.save()
        self.entry = make_entry(self.me, self.work, visibility='private', rating_personal=4,
                                shared_note='Un grand livre.', review='Mon avis privé')

    def share(self, entry=None, expected=201):
        response = self.client.post(share_url((entry or self.entry).pk))
        self.assertEqual(response.status_code, expected, response.content)
        return response.json() if expected == 201 else None

    def token_of(self, body):
        return body['url'].rstrip('/').rsplit('/', 1)[-1]


class ConstraintTests(SharingTestCase):
    def test_database_rules(self):
        now = timezone.now()
        valid = {'sharer': self.me, 'work': self.work, 'created_at': now, 'expires_at': now + timedelta(days=1)}
        cases = [
            {'token': 'short'},
            {'token': 'abc-defg'},
            {'token': 'abcdefgh', 'shared_note': 'x' * 5001},
            {'token': 'abcdefgh', 'rating_personal': 6},
            {'token': 'abcdefgh', 'rating_personal': -1},
            {'token': 'abcdefgh', 'expires_at': now},
        ]
        for case in cases:
            with self.subTest(case=case), self.assertRaises(IntegrityError), transaction.atomic():
                ShareLink.objects.create(**{**valid, **case})
        ShareLink.objects.create(token='abcdefgh', **valid)
        with self.assertRaises(IntegrityError), transaction.atomic():
            ShareLink.objects.create(token='abcdefgh', **valid)


class ShareApiTests(SharingTestCase):
    def test_each_share_makes_a_new_link_valid_thirty_days(self):
        first, second = self.share(), self.share()
        self.assertNotEqual(first['url'], second['url'])
        self.assertRegex(first['url'], r'^https://vulubu\.test/s/[A-Za-z0-9]{8}/$')
        link = ShareLink.objects.get(token=self.token_of(first))
        self.assertEqual(link.expires_at - link.created_at, timedelta(days=30))
        self.assertEqual((link.sharer, link.work), (self.me, self.work))

    def test_the_link_is_a_snapshot_without_the_review(self):
        link = ShareLink.objects.get(token=self.token_of(self.share()))
        self.assertEqual((link.shared_note, link.rating_personal), ('Un grand livre.', 4))
        Entry.objects.filter(pk=self.entry.pk).update(shared_note='Changé', rating_personal=1,
                                                      deleted_at=timezone.now())
        link.refresh_from_db()
        self.assertEqual((link.shared_note, link.rating_personal), ('Un grand livre.', 4))

    def test_any_status_can_be_shared(self):
        entry = make_entry(self.me, self.film, status='planned', finished_on=None, rating_personal=None)
        self.share(entry)

    def test_only_my_live_entries(self):
        self.share(make_entry(self.alice, self.film), expected=404)
        self.share(make_entry(self.me, self.film, deleted_at=timezone.now()), expected=404)
        self.share(Entry(pk=uuid.uuid4()), expected=404)

    def test_needs_an_account(self):
        self.client.force_authenticate(None)
        self.assertEqual(self.client.post(share_url(self.entry.pk)).status_code, 401)

    def test_throttled(self):
        self.set_throttle_rates({'shares': '2/hour'})
        self.share()
        self.share()
        self.share(expected=429)

    def test_the_throttle_works_without_a_configured_rate(self):
        from .views import ShareThrottle

        throttle = ShareThrottle()
        throttle.scope = 'shares'
        self.set_throttle_rates({})
        self.assertEqual(throttle.get_rate(), '60/hour')

    def test_a_token_collision_is_retried(self):
        self.share()
        taken = ShareLink.objects.get().token
        tokens = iter([taken, 'Zz123456'])
        original = services.new_share_token
        services.new_share_token = lambda: next(tokens)
        self.addCleanup(setattr, services, 'new_share_token', original)
        self.assertTrue(self.share()['url'].endswith('/s/Zz123456/'))


class SharePageTests(SharingTestCase):
    def page(self, token, expected=200, lang='en'):
        self.client.force_authenticate(None)  # a friend outside vulubu
        response = self.client.get(page_url(token), {'lang': lang})
        self.assertEqual(response.status_code, expected)
        return response.content.decode()

    def test_shows_the_work_the_note_the_rating_and_the_sharer(self):
        html = self.page(self.token_of(self.share()))
        for expected in ['« Dune »', 'Frank Herbert (Chilton, 1965)', 'Un grand livre.', '★★★★☆', 'Moi',
                         '4 stars out of 5', 'https://www.placedeslibraires.fr/livre/9782266320481',
                         'https://www.librairiesindependantes.com/product/9782266320481/',
                         'href="https://vulubu.test/android"', 'href="https://vulubu.test/"',
                         'property="og:title"', 'noindex']:
            self.assertIn(expected, html)
        self.assertNotIn('Mon avis privé', html)

    def test_the_preview_image_is_the_thumbnail_of_a_portrait_cover(self):
        # Issue #127: WhatsApp and the others show a light image more readily than the full cover.
        from catalog.models import Artwork

        Artwork.objects.create(work=self.work, kind='cover', status='ok', provider='openlibrary',
                               image='artwork/dune.webp', thumbnail='artwork/dune-200.webp', width=600, height=900)
        html = self.page(self.token_of(self.share()))
        self.assertIn('<meta property="og:image" content="https://vulubu.test/media/artwork/dune-200.webp">', html)
        self.assertIn('<meta property="og:image:width" content="200">', html)
        self.assertIn('<meta property="og:image:height" content="300">', html)
        self.assertIn('<img src="https://vulubu.test/media/artwork/dune.webp"', html)
        self.assertIn('<meta name="twitter:card" content="summary">', html)

    def test_a_landscape_image_keeps_the_full_image_in_preview(self):
        # Its 200 px thumbnail would be about 200 × 133: under Facebook's 200 × 200.
        from catalog.models import Artwork

        Artwork.objects.create(work=self.work, kind='poster', status='ok', provider='openlibrary',
                               image='artwork/show.webp', thumbnail='artwork/show-200.webp', width=1200, height=800)
        html = self.page(self.token_of(self.share()))
        self.assertIn('<meta property="og:image" content="https://vulubu.test/media/artwork/show.webp">', html)
        self.assertIn('<meta property="og:image:width" content="1200">', html)
        self.assertNotIn('show-200.webp', html)

    def test_preview_image_rules(self):
        ok = {'status': 'ok', 'url': 'full', 'thumbnail_url': 'thumb'}
        self.assertEqual(sharing.preview_image({**ok, 'width': 400, 'height': 400}),
                         {'url': 'thumb', 'width': 200, 'height': 200})
        self.assertEqual(sharing.preview_image({**ok, 'width': 180, 'height': 400}),  # never enlarged
                         {'url': 'full', 'width': 180, 'height': 400})
        self.assertEqual(sharing.preview_image({'status': 'ok', 'url': 'video', 'thumbnail_url': 'video'}),
                         {'url': 'video', 'width': None, 'height': None})
        self.assertIsNone(sharing.preview_image({'status': 'none', 'url': None}))

    def test_in_french(self):
        html = self.page(self.token_of(self.share()), lang='fr')
        self.assertIn('lang="fr"', html)
        self.assertIn('Partagé par', html)

    def test_missing_fields_are_left_out_with_their_punctuation(self):
        FilmDetails.objects.create(work=self.film, directors=[])
        entry = make_entry(self.me, self.film, rating_personal=None, shared_note='')
        html = self.page(self.token_of(self.share(entry)))
        self.assertIn('« Alien »', html)
        self.assertNotIn('()', html)
        self.assertNotIn('★', html)
        self.assertNotIn('<blockquote>', html)
        self.assertNotIn('placedeslibraires', html)

    def test_isbn10_gives_the_bookshop_links(self):
        self.assertEqual(sharing.isbn13_of(None, '2070368228'), '9782070368228')
        self.assertIsNone(sharing.isbn13_of(None, None))

    def test_unknown_expired_and_inactive(self):
        token = self.token_of(self.share())
        self.page('Nope1234', expected=404)
        self.page('bad', expected=404)
        ShareLink.objects.filter(token=token).update(expires_at=timezone.now() - timedelta(seconds=1),
                                                     created_at=timezone.now() - timedelta(days=31))
        self.assertIn('expired', self.page(token, expected=410))
        self.client.force_authenticate(self.me)
        other = self.token_of(self.share())
        self.me.is_active = False
        self.me.save(update_fields=['is_active'])
        self.page(other, expected=404)

    def test_the_nightly_purge_deletes_the_expired_links(self):
        kept = self.token_of(self.share())
        gone = self.token_of(self.share())
        ShareLink.objects.filter(token=gone).update(expires_at=timezone.now() - timedelta(seconds=1),
                                                    created_at=timezone.now() - timedelta(days=31))
        self.assertEqual(services.purge_share_links(), 1)
        self.assertEqual(list(ShareLink.objects.values_list('token', flat=True)), [kept])

    def test_in_the_data_export_and_gone_with_the_account(self):
        self.share()
        export = self.client.get(reverse('v1:me-export')).json()
        self.assertEqual(export['share_links'][0]['shared_note'], 'Un grand livre.')
        self.me.delete()
        self.assertFalse(ShareLink.objects.exists())

    def test_a_sharer_without_profile_gets_one(self):
        # Accounts made by createsuperuser have no profile: the page must not fail on its pseudo.
        from accounts.models import Profile, User

        admin = User.objects.create_user('root@example.org', 'Une-phrase-longue-42')
        self.assertFalse(Profile.objects.filter(user=admin).exists())
        self.client.force_authenticate(admin)
        token = self.token_of(self.share(make_entry(admin, self.film)))
        self.assertIn('Shared by <strong>root</strong>', self.page(token))
