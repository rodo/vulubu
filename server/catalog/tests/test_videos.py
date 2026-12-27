"""Issue #17: online videos. The platforms are mocked: never a real call."""
from datetime import date

from django.db import IntegrityError, transaction
from django.test import SimpleTestCase, TestCase
from django.urls import reverse

from catalog import services
from catalog.models import Artwork, LookupCache, VideoDetails, Work
from catalog.providers.video import _iso_duration, parse_video_url
from social.models import Follow
from social.tests import make_entry
from vulubu.client import TYPES_HEADER
from vulubu.testing import VulubuTestCase, make_user

from .helpers import MockedProviders, url, with_keys, without_keys

LOOKUP = reverse('v1:work-lookup')
WORKS = reverse('v1:work-list')
RICK = 'dQw4w9WgXcQ'
ALL_TYPES = {f'HTTP_{TYPES_HEADER.upper().replace("-", "_")}': 'book,film,series,video'}


class UrlParsingTests(SimpleTestCase):
    def test_recognised_urls(self):
        cases = {
            f'https://www.youtube.com/watch?v={RICK}': ('youtube', RICK),
            f'https://youtube.com/watch?feature=share&v={RICK}&t=42s&list=PL123': ('youtube', RICK),
            f'https://m.youtube.com/watch?v={RICK}': ('youtube', RICK),
            f'https://music.youtube.com/watch?v={RICK}': ('youtube', RICK),
            f'https://youtu.be/{RICK}?si=abcdef': ('youtube', RICK),
            f'https://www.youtube.com/shorts/{RICK}': ('youtube', RICK),
            f'https://www.youtube.com/embed/{RICK}': ('youtube', RICK),
            f'https://www.youtube.com/live/{RICK}?feature=share': ('youtube', RICK),
            f'https://www.youtube-nocookie.com/embed/{RICK}': ('youtube', RICK),
            # What the YouTube app shares: a title, then the link.
            f'Never Gonna Give You Up https://youtu.be/{RICK}': ('youtube', RICK),
            'https://vimeo.com/22439234': ('vimeo', '22439234'),
            'https://vimeo.com/channels/staffpicks/22439234': ('vimeo', '22439234'),
            'https://player.vimeo.com/video/22439234?h=abc': ('vimeo', '22439234'),
            'https://www.dailymotion.com/video/x8abc12': ('dailymotion', 'x8abc12'),
            'https://www.dailymotion.com/video/x8abc12_un-titre': ('dailymotion', 'x8abc12'),
            'https://dai.ly/x8abc12': ('dailymotion', 'x8abc12'),
            'https://geo.dailymotion.com/player.html?video=x8abc12': ('dailymotion', 'x8abc12'),
        }
        for text, expected in cases.items():
            with self.subTest(text):
                self.assertEqual(parse_video_url(text), expected)

    def test_refused(self):
        for text in [
            '', 'no link here', 'https://www.youtube.com/', 'https://www.youtube.com/watch?v=short',
            'https://www.youtube.com/@RickAstleyYT', 'https://peertube.example/w/abc',
            'https://evil.example/watch?v=dQw4w9WgXcQ', 'https://youtube.com.evil.example/watch?v=dQw4w9WgXcQ',
            'ftp://youtu.be/dQw4w9WgXcQ', 'https://vimeo.com/tsophotography',
            'https://youtu.be/' + 'x' * 600,
        ]:
            with self.subTest(text):
                self.assertIsNone(parse_video_url(text))

    def test_iso_durations(self):
        self.assertEqual(_iso_duration('PT3M33S'), 213)
        self.assertEqual(_iso_duration('PT1H2M3S'), 3723)
        self.assertEqual(_iso_duration('P1DT1H'), 90000)
        self.assertIsNone(_iso_duration('PT0S'))  # a live stream
        self.assertIsNone(_iso_duration('nonsense'))


class VideoApiTestCase(MockedProviders, VulubuTestCase):
    def setUp(self):
        super().setUp()
        self.user = make_user()
        self.client.force_authenticate(self.user)

    def lookup(self, text, expected=200, **headers):
        response = self.client.get(LOOKUP, {'type': 'video', 'url': text}, **headers)
        self.assertEqual(response.status_code, expected, response.content)
        return response.json()

    def create(self, provider, external_id, expected=201):
        response = self.client.post(WORKS, {'type': 'video', 'provider': provider, 'external_id': external_id},
                                    format='json', **ALL_TYPES)
        self.assertEqual(response.status_code, expected, response.content)
        return response.json()


class LookupTests(VideoApiTestCase):
    @without_keys
    def test_youtube_without_key_then_created_then_found_locally(self):
        self.mock_json('youtube', '/oembed', 'youtube_oembed.json')
        body = self.lookup(f'https://youtu.be/{RICK}?si=x', **ALL_TYPES)
        self.assertEqual((body['local'], body['provider'], body['providers_failed']), ([], 'youtube', False))
        [found] = body['external']
        self.assertEqual((found['provider'], found['external_id'], found['people']),
                         ('youtube', RICK, ['Rick Astley']))
        self.assertEqual(found['details']['url'], f'https://www.youtube.com/watch?v={RICK}')
        self.assertIsNone(found['details']['duration_seconds'])  # oEmbed has no duration
        request = self.http.calls[0].request
        self.assertIn('watch%3Fv%3DdQw4w9WgXcQ', request.url)  # the canonical URL, not the pasted one

        work = self.create('youtube', RICK)
        self.assertEqual((work['type'], work['source'], work['people']), ('video', 'youtube', ['Rick Astley']))
        self.assertEqual(work['artwork'], {'status': 'ok', 'url': 'https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg',
                                           'thumbnail_url': 'https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg'})
        self.assertNotIn('checked_at', work['details'])
        self.assertFalse(Artwork.objects.exists())  # linked, never downloaded

        self.http.reset()
        body = self.lookup(f'https://www.youtube.com/watch?v={RICK}&t=10', **ALL_TYPES)
        self.assertEqual(([w['id'] for w in body['local']], body['external']), ([work['id']], []))
        self.assertEqual(len(self.http.calls), 0)
        self.assertEqual(self.create('youtube', RICK, expected=200)['id'], work['id'])  # OEU-5

    @with_keys
    def test_youtube_with_key_has_duration_and_date(self):
        self.mock_json('youtube_api', '/videos', 'youtube_api_video.json')
        [found] = self.lookup(f'https://youtu.be/{RICK}', **ALL_TYPES)['external']
        self.assertEqual(found['details']['duration_seconds'], 213)
        self.assertEqual(found['details']['published_on'], '2009-10-25')
        self.assertEqual(found['year'], 2009)
        self.assertEqual(self.calls_to('youtube'), [])
        key = self.http.calls[0].request
        self.assertIn('key=test-youtube-key', key.url)
        self.assertFalse(LookupCache.objects.filter(query_key__contains='test-youtube-key').exists())

    @with_keys
    def test_youtube_over_quota_falls_back_to_oembed(self):
        self.mock_json('youtube_api', '/videos', {'error': {'errors': [{'reason': 'quotaExceeded'}]}}, status=403)
        self.mock_json('youtube', '/oembed', 'youtube_oembed.json')
        [found] = self.lookup(f'https://youtu.be/{RICK}', **ALL_TYPES)['external']
        self.assertEqual(found['title'], 'Rick Astley - Never Gonna Give You Up (Official Video)')
        self.assertIsNone(found['details']['duration_seconds'])

    def test_vimeo(self):
        self.mock_json('vimeo', '/api/oembed.json', 'vimeo_oembed.json')
        [found] = self.lookup('https://vimeo.com/22439234', **ALL_TYPES)['external']
        self.assertEqual((found['details']['duration_seconds'], found['details']['published_on'], found['people']),
                         (189, '2011-04-15', ['TSO Photography']))
        self.assertEqual(found['details']['thumbnail_url'], 'https://i.vimeocdn.com/video/145026168-640.jpg')

    def test_dailymotion(self):
        self.mock_json('dailymotion', '/video/x8abc12', 'dailymotion_video.json')
        [found] = self.lookup('https://dai.ly/x8abc12', **ALL_TYPES)['external']
        self.assertEqual((found['details']['duration_seconds'], found['details']['published_on'], found['people']),
                         (612, '2023-11-14', ['Science Chaîne']))

    @without_keys
    def test_missing_or_private_video(self):
        for status in (404, 401, 403):
            with self.subTest(status):
                self.http.reset()
                self.mock_status('youtube', '/oembed', status)
                body = self.lookup(f'https://youtu.be/{RICK}', **ALL_TYPES)
                self.assertEqual((body['external'], body['providers_failed']), ([], False))

    @without_keys
    def test_platform_down(self):
        self.mock_status('youtube', '/oembed', 503)
        body = self.lookup(f'https://youtu.be/{RICK}', **ALL_TYPES)
        self.assertEqual((body['external'], body['providers_failed']), ([], True))

    def test_invalid_requests(self):
        body = self.lookup('https://peertube.example/w/abc', 400, **ALL_TYPES)
        self.assertEqual(body['code'], 'unsupported_platform')
        self.assertIn('url', self.client.get(LOOKUP, {'type': 'video'}).json()['errors'])
        response = self.client.get(LOOKUP, {'type': 'book', 'url': f'https://youtu.be/{RICK}'})
        self.assertEqual(response.status_code, 400)
        response = self.client.post(WORKS, {'type': 'video', 'title': 'À la main'}, format='json')
        self.assertEqual(response.status_code, 400)
        self.assertIn('type', response.json()['errors'])
        self.assertEqual(len(self.http.calls), 0)


def make_video(video_id=RICK, platform='youtube', **details):
    work = Work.objects.create(type='video', title='Une vidéo', source=platform)
    VideoDetails.objects.create(work=work, platform=platform, video_id=video_id,
                                url=f'https://www.youtube.com/watch?v={video_id}', **details)
    return work


class ConstraintTests(TestCase):
    def test_constraints(self):
        make_video()
        cases = [
            {'video_id': RICK},  # unique (platform, video_id)
            {'video_id': 'too-short'},
            {'video_id': '12345', 'platform': 'dailymotion', 'url': 'http://insecure.example/x'},
            {'video_id': 'abcdefghijk', 'platform': 'vimeo'},
        ]
        for values in cases:
            with self.subTest(values), self.assertRaises(IntegrityError), transaction.atomic():
                work = Work.objects.create(type='video', title='x', source='youtube')
                values.setdefault('url', 'https://www.youtube.com/watch?v=x')
                VideoDetails.objects.create(work=work, **{'platform': 'youtube', **values})
        with self.assertRaises(IntegrityError), transaction.atomic():
            book = Work.objects.create(type='book', title='x', source='manual')
            VideoDetails.objects.create(work=book, platform='youtube', video_id='abcdefghijk',
                                        url='https://www.youtube.com/watch?v=abcdefghijk')


class OldAppTests(VulubuTestCase):
    """Apps up to 0.7.x throw on a type they do not know: they never receive a video."""

    def setUp(self):
        super().setUp()
        self.me = make_user('me@example.org', pseudo='Moi')
        self.alice = make_user('alice@example.org', pseudo='Alice')
        Follow.objects.create(follower=self.me, followed=self.alice)
        self.client.force_authenticate(self.me)
        self.video = make_video()
        self.book = Work.objects.create(type='book', title='Dune', source='manual')
        self.alice_video = make_entry(self.alice, self.video)
        self.alice_book = make_entry(self.alice, self.book)
        self.my_video = make_entry(self.me, self.video)

    def ids(self, path, **headers):
        response = self.client.get(path, **headers)
        self.assertEqual(response.status_code, 200, response.content)
        return {row['id'] for row in response.json()['results']}

    def test_lists(self):
        feed = reverse('v1:feed')
        self.assertEqual(self.ids(feed), {str(self.alice_book.pk)})
        self.assertEqual(self.ids(feed, **ALL_TYPES), {str(self.alice_book.pk), str(self.alice_video.pk)})
        user = reverse('v1:user-entries', args=['Alice'])
        self.assertEqual(self.ids(user), {str(self.alice_book.pk)})
        self.assertEqual(len(self.ids(user, **ALL_TYPES)), 2)
        self.assertEqual(self.client.get(feed, {'type': 'video'}).status_code, 400)
        self.assertEqual(self.ids(reverse('v1:entry-list')), set())
        self.assertEqual(self.ids(reverse('v1:entry-list'), **ALL_TYPES), {str(self.my_video.pk)})

    def test_single_objects(self):
        for path in [reverse('v1:work-detail', args=[self.video.pk]),
                     reverse('v1:work-entries', args=[self.video.pk]),
                     reverse('v1:shared-entry', args=[self.alice_video.pk]),
                     reverse('v1:entry-detail', args=[self.my_video.pk])]:
            with self.subTest(path):
                self.assertEqual(self.client.get(path).status_code, 404)
                self.assertEqual(self.client.get(path, **ALL_TYPES).status_code, 200)

    def test_profile_counts_and_rankings(self):
        counts = self.client.get(reverse('v1:user-detail', args=['Alice'])).json()['entry_counts']
        self.assertEqual(counts, {'book': 1, 'film': 0, 'series': 0})
        counts = self.client.get(reverse('v1:user-detail', args=['Alice']), **ALL_TYPES).json()['entry_counts']
        self.assertEqual(counts['video'], 1)
        rankings = reverse('v1:rankings')
        self.assertEqual(self.client.get(rankings, {'type': 'video'}).status_code, 400)
        self.assertEqual(self.client.get(rankings, {'type': 'video'}, **ALL_TYPES).status_code, 200)


class CheckVideosTests(MockedProviders, TestCase):
    @without_keys
    def test_gone_then_back(self):
        work = make_video(thumbnail_url='https://i.ytimg.com/vi/x/hqdefault.jpg')
        self.mock_status('youtube', '/oembed', 404)
        self.assertEqual(services.check_videos()['unavailable'], 1)
        work.video_details.refresh_from_db()
        self.assertIsNotNone(work.video_details.unavailable_at)
        self.assertIsNotNone(work.video_details.checked_at)
        self.http.reset()
        self.mock_json('youtube', '/oembed', 'youtube_oembed.json')
        self.assertEqual(services.check_videos()['back'], 1)
        work.video_details.refresh_from_db()
        self.assertIsNone(work.video_details.unavailable_at)
        # The check never reads the lookup cache: two calls, two requests.
        self.assertEqual(len(self.calls_to('youtube')), 1)

    @without_keys
    def test_platform_down_keeps_its_place(self):
        work = make_video()
        self.mock_status('youtube', '/oembed', 503)
        self.assertEqual(services.check_videos()['skipped'], 1)
        work.video_details.refresh_from_db()
        self.assertIsNone(work.video_details.checked_at)

    @with_keys
    def test_completes_a_video_created_without_duration(self):
        work = make_video()
        self.mock_json('youtube_api', '/videos', 'youtube_api_video.json')
        counts = services.check_videos()
        self.assertEqual(counts['completed'], 1)
        work.refresh_from_db()
        work.video_details.refresh_from_db()
        self.assertEqual((work.video_details.duration_seconds, work.video_details.published_on, work.year),
                         (213, date(2009, 10, 25), 2009))
        self.assertEqual(work.video_details.channel, 'Rick Astley')

    def test_oldest_checked_first(self):
        first, second = make_video('aaaaaaaaaaa'), make_video('bbbbbbbbbbb')
        from django.utils import timezone
        VideoDetails.objects.filter(work=first).update(checked_at=timezone.now())
        self.http.add('GET', url('youtube', '/oembed'), json={'title': 'x'})
        services.check_videos(limit=1)
        self.assertIn('bbbbbbbbbbb', self.http.calls[0].request.url)
        second.video_details.refresh_from_db()
        self.assertIsNotNone(second.video_details.checked_at)


class ExportTests(VulubuTestCase):
    def test_a_video_is_exported_with_its_url(self):
        user = make_user()
        make_entry(user, make_video())
        self.client.force_authenticate(user)
        body = self.client.get(reverse('v1:me-export')).json()
        self.assertEqual(body['entries'][0]['work']['url'], f'https://www.youtube.com/watch?v={RICK}')
