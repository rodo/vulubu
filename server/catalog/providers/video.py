"""Online videos (issue #17): YouTube, Vimeo and Dailymotion, recognised by their URLs.

A video is identified by (platform, video id). Its URL is parsed here, never
fetched: the server only calls the three platforms' own endpoints (oEmbed,
YouTube Data API, Dailymotion API), so a pasted URL cannot reach anything else.
"""
import re
from datetime import UTC, date, datetime
from urllib.parse import parse_qs, urlsplit

from django.conf import settings

from ..models import VIDEO_ID_REGEX, VideoPlatform, WorkType
from .base import Candidate, Provider, clip, positive
from .http import NOT_FOUND, ProviderError, get_json

URL_MAX_LENGTH = 500
_URL_IN_TEXT = re.compile(r'https?://\S+', re.IGNORECASE)


def first_url(text: str) -> str | None:
    """The first http(s) URL of a text: the YouTube app shares "Title https://youtu.be/…"."""
    match = _URL_IN_TEXT.search(text or '')
    return match.group(0).rstrip('.,;)>]"\'') if match else None


def _valid(platform: str, video_id: str | None) -> str | None:
    return video_id if video_id and re.fullmatch(VIDEO_ID_REGEX[platform].strip('^$'), video_id) else None


def _host(parts) -> str:
    host = (parts.hostname or '').lower()
    return host[4:] if host.startswith('www.') else host


def _youtube(parts) -> str | None:
    host, segments = _host(parts), [s for s in parts.path.split('/') if s]
    if host == 'youtu.be':
        return segments[0] if segments else None
    if host not in ('youtube.com', 'm.youtube.com', 'music.youtube.com', 'youtube-nocookie.com'):
        return None
    if segments[:1] == ['watch']:
        return (parse_qs(parts.query).get('v') or [None])[0]
    if len(segments) >= 2 and segments[0] in ('shorts', 'embed', 'live', 'v'):
        return segments[1]
    return None


def _vimeo(parts) -> str | None:
    host, segments = _host(parts), [s for s in parts.path.split('/') if s]
    if host == 'player.vimeo.com':
        return segments[1] if segments[:1] == ['video'] and len(segments) > 1 else None
    if host != 'vimeo.com':
        return None
    # vimeo.com/<id>, vimeo.com/channels/<name>/<id>, vimeo.com/groups/<name>/videos/<id>
    numbers = [s for s in segments if s.isdigit()]
    return numbers[0] if numbers else None


def _dailymotion(parts) -> str | None:
    host, segments = _host(parts), [s for s in parts.path.split('/') if s]
    if host == 'dai.ly':
        return segments[0] if segments else None
    if host == 'geo.dailymotion.com':
        return (parse_qs(parts.query).get('video') or [None])[0]
    if host in ('dailymotion.com', 'm.dailymotion.com') and len(segments) >= 2 and segments[0] == 'video':
        return segments[1].split('_')[0]  # /video/x8abc12_some-title
    return None


PARSERS = {VideoPlatform.YOUTUBE: _youtube, VideoPlatform.VIMEO: _vimeo, VideoPlatform.DAILYMOTION: _dailymotion}


def parse_video_url(text: str) -> tuple[str, str] | None:
    """(platform, video id) of a video URL (or of the first URL of a shared text), else None.

    A timestamp, a playlist or tracking parameters are dropped: the same video
    always gives the same pair.
    """
    url = first_url(text)
    if not url or len(url) > URL_MAX_LENGTH:
        return None
    parts = urlsplit(url)
    if parts.scheme.lower() not in ('http', 'https'):
        return None
    for platform, parser in PARSERS.items():
        video_id = _valid(platform, parser(parts))
        if video_id:
            return platform, video_id
    return None


def watch_url(platform: str, video_id: str) -> str:
    return {
        VideoPlatform.YOUTUBE: f'https://www.youtube.com/watch?v={video_id}',
        VideoPlatform.VIMEO: f'https://vimeo.com/{video_id}',
        VideoPlatform.DAILYMOTION: f'https://www.dailymotion.com/video/{video_id}',
    }[platform]


def _https(url) -> str | None:
    url = (url or '').strip()
    return url if url.startswith('https://') and len(url) <= URL_MAX_LENGTH else None


def _iso_duration(value) -> int | None:
    """ISO 8601 duration of the YouTube Data API ("PT1H2M3S", "P1DT2H") in seconds."""
    match = re.fullmatch(r'P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?', value or '')
    if not match:
        return None
    days, hours, minutes, seconds = (int(g or 0) for g in match.groups())
    return positive(((days * 24 + hours) * 60 + minutes) * 60 + seconds)


def _date(value) -> date | None:
    """A date from "2012-06-20T22:45:24Z", "2013-03-29 18:07:08" or a Unix timestamp."""
    if isinstance(value, (int, float)) and value > 0:
        return datetime.fromtimestamp(value, UTC).date()
    match = re.match(r'^(\d{4})-(\d{2})-(\d{2})', str(value or ''))
    if not match:
        return None
    try:
        return date(*map(int, match.groups()))
    except ValueError:
        return None


class VideoProvider(Provider):
    """One platform. `details(video_id)` builds the candidate; `exists(video_id)` checks
    that the platform still shows it, without the lookup cache."""

    work_type = WorkType.VIDEO
    platform = ''

    def candidate(self, video_id: str, title, channel=None, duration=None, published=None, thumbnail=None,
                  synopsis='') -> Candidate | None:
        title = clip(title, 500)
        if not title:
            return None
        published_on = _date(published)
        thumbnail = _https(thumbnail)
        return Candidate(
            type=WorkType.VIDEO, source=self.name, external_id=video_id, title=title,
            year=published_on.year if published_on and 1000 <= published_on.year <= 2100 else None,
            synopsis=clip(synopsis, 2000),
            details={
                'platform': self.platform,
                'video_id': video_id,
                'url': watch_url(self.platform, video_id),
                'channel': clip(channel, 200) or None,
                'duration_seconds': positive(duration),
                'published_on': published_on.isoformat() if published_on else None,
                'thumbnail_url': thumbnail,
            },
            # Shown in the lookup results; never downloaded: _insert stores no artwork for a video.
            artwork_url=thumbnail,
        )

    def search(self, query, author=None, language='fr'):
        return []  # a video is found by its URL only

    def lookup_url(self, video_id: str, language: str = 'fr') -> list[Candidate]:
        candidate = self.details(video_id, language)
        return [candidate] if candidate else []

    def exists(self, video_id: str) -> bool:
        """False when the platform answers that the video is gone or private."""
        raise NotImplementedError

    def oembed(self, video_id: str, cached: bool = True):
        params = {'url': watch_url(self.platform, video_id), 'format': 'json'}
        if cached:
            return self.fetch(f'oembed:{video_id}', self.oembed_path, params)
        return get_json(self.base_url + self.oembed_path, params=params)


def _gone(exc: ProviderError) -> bool:
    # oEmbed answers 401 or 403 for a private video, 404 or 410 for a deleted one.
    return getattr(exc, 'status', None) in (401, 403, 404, 410)


class YouTubeProvider(VideoProvider):
    name = key = 'youtube'
    platform = VideoPlatform.YOUTUBE
    oembed_path = '/oembed'

    def data_api(self, video_id: str, cached: bool = True):
        """The Data API (1 quota unit a call), when YOUTUBE_API_KEY is set: duration and date."""
        url = settings.CATALOG_PROVIDER_URLS['youtube_api'] + '/videos'
        params = {'id': video_id, 'part': 'snippet,contentDetails', 'key': settings.YOUTUBE_API_KEY}
        if cached:
            from .http import cached_get_json
            # The key never enters the cache key.
            return cached_get_json(self.work_type, self.name, f'api:{video_id}', url, params)
        return get_json(url, params=params)

    def from_api(self, video_id: str, payload) -> Candidate | None:
        items = (payload or {}).get('items') or []
        if not items:
            return None
        snippet, content = items[0].get('snippet') or {}, items[0].get('contentDetails') or {}
        thumbnails = snippet.get('thumbnails') or {}
        best = next((thumbnails[size]['url'] for size in ('high', 'medium', 'default')
                     if (thumbnails.get(size) or {}).get('url')), None)
        return self.candidate(video_id, snippet.get('title'), snippet.get('channelTitle'),
                              _iso_duration(content.get('duration')), snippet.get('publishedAt'), best,
                              snippet.get('description'))

    def from_oembed(self, video_id: str, payload) -> Candidate | None:
        if not payload or payload == NOT_FOUND:
            return None
        return self.candidate(video_id, payload.get('title'), payload.get('author_name'),
                              thumbnail=payload.get('thumbnail_url')
                              or f'https://i.ytimg.com/vi/{video_id}/hqdefault.jpg')

    def details(self, external_id, language='fr'):
        if settings.YOUTUBE_API_KEY:
            try:
                return self.from_api(external_id, self.data_api(external_id))
            except ProviderError:
                pass  # no quota left, or unreachable: oEmbed, completed later (decision 31)
        try:
            return self.from_oembed(external_id, self.oembed(external_id))
        except ProviderError as exc:
            if _gone(exc):
                return None
            raise

    def complete(self, external_id) -> Candidate | None:
        """The Data API's answer, for a video created without its duration (no key or no quota)."""
        if not settings.YOUTUBE_API_KEY:
            return None
        return self.from_api(external_id, self.data_api(external_id, cached=False))

    def exists(self, video_id):
        if settings.YOUTUBE_API_KEY:
            try:
                return bool((self.data_api(video_id, cached=False) or {}).get('items'))
            except ProviderError:
                pass
        try:
            return self.oembed(video_id, cached=False) != NOT_FOUND
        except ProviderError as exc:
            if _gone(exc):
                return False
            raise


class VimeoProvider(VideoProvider):
    name = key = 'vimeo'
    platform = VideoPlatform.VIMEO
    oembed_path = '/api/oembed.json'

    def details(self, external_id, language='fr'):
        try:
            payload = self.oembed(external_id)
        except ProviderError as exc:
            if _gone(exc):
                return None
            raise
        if not payload:
            return None
        # Vimeo's oEmbed also gives the duration (seconds) and the upload date.
        return self.candidate(external_id, payload.get('title'), payload.get('author_name'),
                              payload.get('duration'), payload.get('upload_date'), payload.get('thumbnail_url'),
                              payload.get('description'))

    def exists(self, video_id):
        try:
            return self.oembed(video_id, cached=False) != NOT_FOUND
        except ProviderError as exc:
            if _gone(exc):
                return False
            raise


class DailymotionProvider(VideoProvider):
    """Dailymotion's public API needs no key and gives everything oEmbed gives, plus the
    duration and the date: one call."""

    name = key = 'dailymotion'
    platform = VideoPlatform.DAILYMOTION
    FIELDS = 'id,title,owner.screenname,duration,created_time,thumbnail_720_url,description'

    def video(self, video_id: str, cached: bool = True):
        path, params = f'/video/{video_id}', {'fields': self.FIELDS}
        if cached:
            return self.fetch(f'video:{video_id}', path, params)
        return get_json(self.base_url + path, params=params)

    def details(self, external_id, language='fr'):
        try:
            payload = self.video(external_id)
        except ProviderError as exc:
            if _gone(exc):
                return None
            raise
        if not payload:
            return None
        return self.candidate(external_id, payload.get('title'), payload.get('owner.screenname'),
                              payload.get('duration'), payload.get('created_time'),
                              payload.get('thumbnail_720_url'), payload.get('description'))

    def exists(self, video_id):
        try:
            return self.video(video_id, cached=False) != NOT_FOUND
        except ProviderError as exc:
            if _gone(exc):
                return False
            raise
