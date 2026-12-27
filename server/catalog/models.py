"""Shared catalogue of works (docs/data-model.md § 5).

A work has a common trunk (`Work`) and one details table per type. The
composite foreign keys `(work_id, work_type) → catalog_work (id, type)` that
tie a details row to a work of the right type are added by `RunSQL` in the
migrations: Django cannot declare them.
"""
from django.conf import settings
from django.contrib.postgres.fields import ArrayField
from django.contrib.postgres.indexes import GinIndex
from django.db import models
from django.db.models import Q
from django.db.models.functions import Now
from django.utils.translation import gettext_lazy as _

import vulubu.db  # noqa: F401  (registers the `length` lookup)

from .normalize import normalize_title


class WorkType(models.TextChoices):
    BOOK = 'book', _('book')
    FILM = 'film', _('film')
    SERIES = 'series', _('series')
    VIDEO = 'video', _('video')


class Source(models.TextChoices):
    OPENLIBRARY = 'openlibrary', 'Open Library'
    GOOGLEBOOKS = 'googlebooks', 'Google Books'
    TMDB = 'tmdb', 'TMDB'
    OMDB = 'omdb', 'OMDb'
    TVMAZE = 'tvmaze', 'TVmaze'
    YOUTUBE = 'youtube', 'YouTube'
    VIMEO = 'vimeo', 'Vimeo'
    DAILYMOTION = 'dailymotion', 'Dailymotion'
    MANUAL = 'manual', _('manual')


EXTERNAL_SOURCES = [s for s in Source.values if s != Source.MANUAL]
IMDB_REGEX = r'^tt[0-9]{7,10}$'


def _text_array():
    return ArrayField(models.TextField(), default=list, db_default='{}', blank=True)


class Work(models.Model):
    id = models.UUIDField(primary_key=True, db_default=models.Func(function='uuidv7', output_field=models.UUIDField()))
    type = models.TextField(_('type'), choices=WorkType.choices)
    title = models.TextField(_('title'))
    title_normalized = models.TextField(editable=False)
    original_title = models.TextField(_('original title'), null=True, blank=True)
    year = models.IntegerField(_('year'), null=True, blank=True)
    original_language = models.TextField(_('original language'), null=True, blank=True)
    genres = _text_array()
    synopsis = models.TextField(_('synopsis'), blank=True, default='', db_default='')
    source = models.TextField(_('source'), choices=Source.choices)
    created_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.SET_NULL,
        related_name='+', db_index=False,
    )
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())
    updated_at = models.DateTimeField(auto_now=True, db_default=Now())

    class Meta:
        verbose_name = _('work')
        verbose_name_plural = _('works')
        constraints = [
            models.UniqueConstraint(fields=['id', 'type'], name='catalog_work_id_type_uniq'),
            models.CheckConstraint(condition=Q(type__in=WorkType.values), name='catalog_work_type_valid'),
            models.CheckConstraint(
                condition=Q(title__length__gte=1, title__length__lte=500), name='catalog_work_title_length',
            ),
            models.CheckConstraint(
                condition=Q(original_title__length__lte=500), name='catalog_work_original_title_length',
            ),
            models.CheckConstraint(condition=Q(year__gte=1000, year__lte=2100), name='catalog_work_year_range'),
            models.CheckConstraint(
                condition=Q(original_language__regex=r'^[a-z]{2,3}$'), name='catalog_work_original_language_format',
            ),
            models.CheckConstraint(condition=Q(synopsis__length__lte=2000), name='catalog_work_synopsis_length'),
            models.CheckConstraint(condition=Q(source__in=Source.values), name='catalog_work_source_valid'),
        ]
        indexes = [
            models.Index(fields=['type', 'title_normalized', 'year'], name='catalog_work_dedup_idx'),
            GinIndex(fields=['title_normalized'], opclasses=['gin_trgm_ops'], name='catalog_work_title_trgm'),
            models.Index(fields=['created_by'], name='catalog_work_created_by_idx'),
            models.Index(fields=['type', 'created_at'], name='catalog_work_type_created_idx'),
        ]

    def __str__(self):
        return f'{self.title} ({self.year})' if self.year else self.title

    def save(self, *args, **kwargs):
        self.title_normalized = normalize_title(self.title)
        if kwargs.get('update_fields') is not None and 'title' in kwargs['update_fields']:
            kwargs['update_fields'] = {*kwargs['update_fields'], 'title_normalized'}
        super().save(*args, **kwargs)

    @property
    def details(self):
        """The details row of the work's type, or None."""
        name = DETAILS_RELATED_NAME[self.type]
        try:
            return getattr(self, name)
        except models.ObjectDoesNotExist:
            return None


class BaseDetails(models.Model):
    """One details table per type, 1-1 with `Work` (docs/data-model.md § 5.2)."""

    WORK_TYPE = None

    class Meta:
        abstract = True


class BookDetails(BaseDetails):
    WORK_TYPE = WorkType.BOOK

    work = models.OneToOneField(Work, primary_key=True, on_delete=models.CASCADE, related_name='book_details')
    work_type = models.TextField(default=WorkType.BOOK, db_default=WorkType.BOOK, editable=False)
    isbn13 = models.TextField('ISBN-13', null=True, blank=True)
    isbn10 = models.TextField('ISBN-10', null=True, blank=True)
    authors = _text_array()
    translators = _text_array()
    publisher = models.TextField(_('publisher'), null=True, blank=True)
    collection = models.TextField(_('collection'), null=True, blank=True)
    page_count = models.IntegerField(_('page count'), null=True, blank=True)
    openlibrary_id = models.TextField(null=True, blank=True)
    googlebooks_id = models.TextField(null=True, blank=True)

    class Meta:
        db_table = 'catalog_book_details'
        verbose_name = _('book details')
        constraints = [
            models.CheckConstraint(condition=Q(work_type=WorkType.BOOK), name='catalog_book_details_work_type'),
            models.CheckConstraint(condition=Q(isbn13__regex=r'^97[89][0-9]{10}$'), name='catalog_book_isbn13_format'),
            models.CheckConstraint(condition=Q(isbn10__regex=r'^[0-9]{9}[0-9X]$'), name='catalog_book_isbn10_format'),
            models.CheckConstraint(condition=Q(publisher__length__lte=200), name='catalog_book_publisher_length'),
            models.CheckConstraint(condition=Q(collection__length__lte=200), name='catalog_book_collection_length'),
            models.CheckConstraint(condition=Q(page_count__gt=0), name='catalog_book_page_count_positive'),
            # Several books without ISBN are allowed: NULLS DISTINCT on purpose.
            models.UniqueConstraint(fields=['isbn13'], name='catalog_book_isbn13_uniq'),
        ]


class FilmDetails(BaseDetails):
    WORK_TYPE = WorkType.FILM

    work = models.OneToOneField(Work, primary_key=True, on_delete=models.CASCADE, related_name='film_details')
    work_type = models.TextField(default=WorkType.FILM, db_default=WorkType.FILM, editable=False)
    tmdb_id = models.IntegerField(null=True, blank=True)
    imdb_id = models.TextField(null=True, blank=True)
    directors = _text_array()
    cast_members = _text_array()
    countries = _text_array()
    runtime_minutes = models.IntegerField(_('runtime (minutes)'), null=True, blank=True)

    class Meta:
        db_table = 'catalog_film_details'
        verbose_name = _('film details')
        constraints = [
            models.CheckConstraint(condition=Q(work_type=WorkType.FILM), name='catalog_film_details_work_type'),
            models.CheckConstraint(condition=Q(tmdb_id__gt=0), name='catalog_film_tmdb_id_positive'),
            models.CheckConstraint(condition=Q(imdb_id__regex=IMDB_REGEX), name='catalog_film_imdb_id_format'),
            models.CheckConstraint(condition=Q(runtime_minutes__gt=0), name='catalog_film_runtime_positive'),
            models.UniqueConstraint(fields=['tmdb_id'], name='catalog_film_tmdb_uniq'),
            models.UniqueConstraint(fields=['imdb_id'], name='catalog_film_imdb_uniq'),
        ]


class SourceStatus(models.TextChoices):
    ONGOING = 'ongoing', _('ongoing')
    ENDED = 'ended', _('ended')
    CANCELED = 'canceled', _('canceled')


class SeriesDetails(BaseDetails):
    WORK_TYPE = WorkType.SERIES

    work = models.OneToOneField(Work, primary_key=True, on_delete=models.CASCADE, related_name='series_details')
    work_type = models.TextField(default=WorkType.SERIES, db_default=WorkType.SERIES, editable=False)
    tmdb_id = models.IntegerField(null=True, blank=True)
    imdb_id = models.TextField(null=True, blank=True)
    tvmaze_id = models.IntegerField(null=True, blank=True)
    creators = _text_array()
    cast_members = _text_array()
    network = models.TextField(_('network'), null=True, blank=True)
    countries = _text_array()
    first_year = models.IntegerField(_('first year'), null=True, blank=True)
    last_year = models.IntegerField(_('last year'), null=True, blank=True)
    season_count = models.IntegerField(_('season count'), null=True, blank=True)
    episode_count = models.IntegerField(_('episode count'), null=True, blank=True)
    episode_runtime_minutes = models.IntegerField(_('episode runtime (minutes)'), null=True, blank=True)
    source_status = models.TextField(_('status'), choices=SourceStatus.choices, null=True, blank=True)

    class Meta:
        db_table = 'catalog_series_details'
        verbose_name = _('series details')
        constraints = [
            models.CheckConstraint(condition=Q(work_type=WorkType.SERIES), name='catalog_series_details_work_type'),
            models.CheckConstraint(condition=Q(tmdb_id__gt=0), name='catalog_series_tmdb_id_positive'),
            models.CheckConstraint(condition=Q(imdb_id__regex=IMDB_REGEX), name='catalog_series_imdb_id_format'),
            models.CheckConstraint(condition=Q(tvmaze_id__gt=0), name='catalog_series_tvmaze_id_positive'),
            models.CheckConstraint(condition=Q(network__length__lte=200), name='catalog_series_network_length'),
            models.CheckConstraint(
                condition=Q(first_year__gte=1900, first_year__lte=2100), name='catalog_series_first_year_range',
            ),
            models.CheckConstraint(
                condition=Q(last_year__gte=1900, last_year__lte=2100), name='catalog_series_last_year_range',
            ),
            models.CheckConstraint(condition=Q(season_count__gte=0), name='catalog_series_season_count_positive'),
            models.CheckConstraint(condition=Q(episode_count__gte=0), name='catalog_series_episode_count_positive'),
            models.CheckConstraint(
                condition=Q(episode_runtime_minutes__gt=0), name='catalog_series_episode_runtime_positive',
            ),
            models.CheckConstraint(
                condition=Q(source_status__in=SourceStatus.values), name='catalog_series_source_status_valid',
            ),
            models.CheckConstraint(
                condition=Q(last_year__isnull=True) | Q(first_year__isnull=True) | Q(last_year__gte=models.F('first_year')),
                name='catalog_series_years',
            ),
            models.UniqueConstraint(fields=['tmdb_id'], name='catalog_series_tmdb_uniq'),
            models.UniqueConstraint(fields=['imdb_id'], name='catalog_series_imdb_uniq'),
            models.UniqueConstraint(fields=['tvmaze_id'], name='catalog_series_tvmaze_uniq'),
        ]


class VideoPlatform(models.TextChoices):
    """Issue #17: the platforms whose URLs are recognised (also `catalog_work.source`)."""

    YOUTUBE = 'youtube', 'YouTube'
    VIMEO = 'vimeo', 'Vimeo'
    DAILYMOTION = 'dailymotion', 'Dailymotion'


# The shape of a video id on each platform (docs/data-model.md § 5.2).
VIDEO_ID_REGEX = {
    VideoPlatform.YOUTUBE: r'^[A-Za-z0-9_-]{11}$',
    VideoPlatform.VIMEO: r'^[0-9]{1,12}$',
    VideoPlatform.DAILYMOTION: r'^[A-Za-z0-9]{5,20}$',
}


class VideoDetails(BaseDetails):
    """One online video (issue #17): a work per (platform, video id). The thumbnail is
    a link to the platform's image, not a stored artwork."""

    WORK_TYPE = WorkType.VIDEO

    work = models.OneToOneField(Work, primary_key=True, on_delete=models.CASCADE, related_name='video_details')
    work_type = models.TextField(default=WorkType.VIDEO, db_default=WorkType.VIDEO, editable=False)
    platform = models.TextField(_('platform'), choices=VideoPlatform.choices)
    video_id = models.TextField(_('video id'))
    url = models.TextField(_('URL'))
    channel = models.TextField(_('channel'), null=True, blank=True)
    duration_seconds = models.IntegerField(_('duration (seconds)'), null=True, blank=True)
    published_on = models.DateField(_('publication date'), null=True, blank=True)
    thumbnail_url = models.TextField(_('thumbnail URL'), null=True, blank=True)
    # Set by the nightly check when the platform no longer shows the video; cleared if it comes back.
    unavailable_at = models.DateTimeField(_('unavailable since'), null=True, blank=True)
    checked_at = models.DateTimeField(null=True, blank=True, editable=False)

    class Meta:
        db_table = 'catalog_video_details'
        verbose_name = _('video details')
        constraints = [
            models.CheckConstraint(condition=Q(work_type=WorkType.VIDEO), name='catalog_video_details_work_type'),
            models.CheckConstraint(condition=Q(platform__in=VideoPlatform.values), name='catalog_video_platform_valid'),
            models.CheckConstraint(
                condition=(Q(platform=VideoPlatform.YOUTUBE, video_id__regex=VIDEO_ID_REGEX[VideoPlatform.YOUTUBE])
                           | Q(platform=VideoPlatform.VIMEO, video_id__regex=VIDEO_ID_REGEX[VideoPlatform.VIMEO])
                           | Q(platform=VideoPlatform.DAILYMOTION,
                               video_id__regex=VIDEO_ID_REGEX[VideoPlatform.DAILYMOTION])),
                name='catalog_video_id_format',
            ),
            models.CheckConstraint(condition=Q(url__regex=r'^https://') & Q(url__length__lte=500),
                                   name='catalog_video_url_format'),
            models.CheckConstraint(condition=Q(channel__length__lte=200), name='catalog_video_channel_length'),
            models.CheckConstraint(condition=Q(duration_seconds__gt=0), name='catalog_video_duration_positive'),
            models.CheckConstraint(
                condition=Q(thumbnail_url__regex=r'^https://') & Q(thumbnail_url__length__lte=500),
                name='catalog_video_thumbnail_url_format',
            ),
            models.UniqueConstraint(fields=['platform', 'video_id'], name='catalog_video_platform_id_uniq'),
        ]
        indexes = [
            # The nightly check takes the videos checked longest ago (never checked first).
            models.Index(models.F('checked_at').asc(nulls_first=True), name='catalog_video_checked_idx'),
        ]


DETAILS_MODELS = {
    WorkType.BOOK: BookDetails,
    WorkType.FILM: FilmDetails,
    WorkType.SERIES: SeriesDetails,
    WorkType.VIDEO: VideoDetails,
}
DETAILS_RELATED_NAME = {
    WorkType.BOOK: 'book_details',
    WorkType.FILM: 'film_details',
    WorkType.SERIES: 'series_details',
    WorkType.VIDEO: 'video_details',
}


class ArtworkKind(models.TextChoices):
    COVER = 'cover', _('cover')
    POSTER = 'poster', _('poster')


class ArtworkStatus(models.TextChoices):
    PENDING = 'pending', _('pending')
    OK = 'ok', _('ok')
    NONE = 'none', _('none')
    ERROR = 'error', _('error')


ARTWORK_PROVIDERS = [*EXTERNAL_SOURCES, 'upload']


def artwork_kind(work_type: str) -> str:
    return ArtworkKind.COVER if work_type == WorkType.BOOK else ArtworkKind.POSTER


class Artwork(models.Model):
    """Cover or poster, stored once per work (docs/data-model.md § 5.3)."""

    work = models.OneToOneField(Work, primary_key=True, on_delete=models.CASCADE, related_name='artwork')
    kind = models.TextField(choices=ArtworkKind.choices)
    status = models.TextField(choices=ArtworkStatus.choices, default=ArtworkStatus.PENDING, db_default=ArtworkStatus.PENDING)
    provider = models.TextField(null=True, blank=True)
    source_url = models.TextField(null=True, blank=True)
    image = models.TextField(null=True, blank=True)
    thumbnail = models.TextField(null=True, blank=True)
    content_sha256 = models.TextField(null=True, blank=True)
    width = models.IntegerField(null=True, blank=True)
    height = models.IntegerField(null=True, blank=True)
    attempts = models.IntegerField(default=0, db_default=0)
    last_error = models.TextField(null=True, blank=True)
    uploaded_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.SET_NULL,
        related_name='+', db_index=False,
    )
    fetched_at = models.DateTimeField(null=True, blank=True)
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())
    updated_at = models.DateTimeField(auto_now=True, db_default=Now())

    class Meta:
        verbose_name = _('artwork')
        verbose_name_plural = _('artwork')
        constraints = [
            models.CheckConstraint(condition=Q(kind__in=ArtworkKind.values), name='catalog_artwork_kind_valid'),
            models.CheckConstraint(condition=Q(status__in=ArtworkStatus.values), name='catalog_artwork_status_valid'),
            models.CheckConstraint(condition=Q(provider__in=ARTWORK_PROVIDERS), name='catalog_artwork_provider_valid'),
            models.CheckConstraint(
                condition=Q(content_sha256__regex=r'^[0-9a-f]{64}$'), name='catalog_artwork_sha256_format',
            ),
            models.CheckConstraint(condition=Q(width__gt=0), name='catalog_artwork_width_positive'),
            models.CheckConstraint(condition=Q(height__gt=0), name='catalog_artwork_height_positive'),
            models.CheckConstraint(condition=Q(attempts__gte=0), name='catalog_artwork_attempts_positive'),
            models.CheckConstraint(condition=Q(last_error__length__lte=1000), name='catalog_artwork_last_error_length'),
            models.CheckConstraint(
                condition=~Q(status=ArtworkStatus.OK) | Q(image__isnull=False, thumbnail__isnull=False),
                name='catalog_artwork_ok_has_image',
            ),
            models.CheckConstraint(
                condition=~Q(provider='upload') | Q(uploaded_by__isnull=False) | ~Q(status=ArtworkStatus.OK),
                name='catalog_artwork_upload_has_user',
            ),
        ]
        indexes = [
            models.Index(
                fields=['updated_at'], name='catalog_artwork_todo_idx',
                condition=Q(status__in=[ArtworkStatus.PENDING, ArtworkStatus.ERROR]),
            ),
            models.Index(fields=['uploaded_by'], name='catalog_artwork_uploader_idx'),
        ]

    def __str__(self):
        return f'{self.kind} {self.work_id} ({self.status})'


class LookupCache(models.Model):
    """Raw provider answers kept 30 days (docs/data-model.md § 5.4)."""

    work_type = models.TextField(choices=WorkType.choices)
    provider = models.TextField()
    query_key = models.TextField()
    payload = models.JSONField()
    fetched_at = models.DateTimeField(db_default=Now())

    class Meta:
        db_table = 'catalog_lookup_cache'
        verbose_name = _('lookup cache entry')
        verbose_name_plural = _('lookup cache')
        constraints = [
            models.UniqueConstraint(fields=['work_type', 'provider', 'query_key'], name='catalog_lookup_cache_uniq'),
            models.CheckConstraint(condition=Q(work_type__in=WorkType.values), name='catalog_lookup_cache_work_type_valid'),
            models.CheckConstraint(condition=Q(provider__in=EXTERNAL_SOURCES), name='catalog_lookup_cache_provider_valid'),
        ]
        indexes = [
            models.Index(fields=['fetched_at'], name='catalog_lookup_fetched_idx'),
        ]
