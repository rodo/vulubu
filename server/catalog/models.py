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
from django.db.models import Prefetch, Q
from django.db.models.functions import Now
from django.utils.translation import gettext_lazy as _

import vulubu.db  # noqa: F401  (registers the `length` lookup)
from vulubu.db import PgEnumField

from .normalize import normalize_title


class WorkType(models.TextChoices):
    BOOK = 'book', _('book')
    FILM = 'film', _('film')
    SERIES = 'series', _('series')
    VIDEO = 'video', _('video')
    SHOW = 'show', _('show')


class Source(models.TextChoices):
    OPENLIBRARY = 'openlibrary', 'Open Library'
    GOOGLEBOOKS = 'googlebooks', 'Google Books'
    TMDB = 'tmdb', 'TMDB'
    OMDB = 'omdb', 'OMDb'
    TVMAZE = 'tvmaze', 'TVmaze'
    YOUTUBE = 'youtube', 'YouTube'
    VIMEO = 'vimeo', 'Vimeo'
    DAILYMOTION = 'dailymotion', 'Dailymotion'
    DATATOURISME = 'datatourisme', 'DATAtourisme'
    BNF = 'bnf', 'BnF'
    MANUAL = 'manual', _('manual')


EXTERNAL_SOURCES = [s for s in Source.values if s != Source.MANUAL]
IMDB_REGEX = r'^tt[0-9]{7,10}$'
VENUE_POSTAL_CODE_REGEX = r'^[0-9A-Z][0-9A-Z -]{1,8}[0-9A-Z]$'
VENUE_INSEE_REGEX = r'^([0-9]{2}|2A|2B)[0-9]{3}$'
DEFAULT_TIMEZONE = 'Europe/Paris'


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

    @classmethod
    def from_db(cls, db, field_names, values):
        work = super().from_db(db, field_names, values)
        if work.__dict__.get('type', WorkType.SHOW) != WorkType.SHOW:
            # Only a show has performances (decision 33): mark them as already loaded, so
            # that `work_prefetch` costs no query on a list without any show.
            work._prefetched_objects_cache = {'performances': Performance.objects.none()}
        return work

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


class BookKind(models.TextChoices):
    """Issue #24: the form of a book, apart from its genres (a crime novel: form `novel`, genre
    crime). Stored as the PostgreSQL ENUM `book_kind`: a new value needs `ALTER TYPE book_kind
    ADD VALUE` in a migration, at the place it takes in this list."""

    NOVEL = 'novel', _('novel')
    SHORT_STORIES = 'short_stories', _('short stories')
    NOVELLA = 'novella', _('novella')
    POETRY = 'poetry', _('poetry')
    THEATRE = 'theatre', _('play')
    TALE = 'tale', _('tale')
    COMIC = 'comic', _('comic')
    MANGA = 'manga', _('manga')
    ESSAY = 'essay', _('essay')
    BIOGRAPHY = 'biography', _('biography')
    MEMOIR = 'memoir', _('memoir')
    NARRATIVE = 'narrative', _('narrative non-fiction')
    DIARY_LETTERS = 'diary_letters', _('diary or letters')
    REFERENCE = 'reference', _('non-fiction')
    PRACTICAL = 'practical', _('how-to')
    OTHER = 'other', _('other')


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
    kind = PgEnumField(_('form'), enum_name='book_kind', choices=BookKind.choices, null=True, blank=True)
    openlibrary_id = models.TextField(null=True, blank=True)
    googlebooks_id = models.TextField(null=True, blank=True)
    # Issue #88: the ark of the BnF record, e.g. ark:/12148/cb35224436w.
    bnf_id = models.TextField(null=True, blank=True)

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
            models.CheckConstraint(condition=Q(bnf_id__regex=r'^ark:/12148/[a-z0-9]+$'), name='catalog_book_bnf_id_format'),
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


class ShowKind(models.TextChoices):
    """Decision 33: the kind of a show; the list may grow."""

    THEATRE = 'theatre', _('theatre')
    CONCERT = 'concert', _('concert')
    DANCE = 'dance', _('dance')
    OPERA = 'opera', _('opera')
    MUSICAL = 'musical', _('musical')
    COMEDY = 'comedy', _('comedy')
    CIRCUS = 'circus', _('circus')
    PUPPETRY = 'puppetry', _('puppetry')
    OTHER = 'other', _('other')


# The kinds that have playwrights and directors, and those that have opening acts
# (specifications.md § 3.2). A show without kind accepts every field.
STAGE_KINDS = (ShowKind.THEATRE, ShowKind.OPERA, ShowKind.MUSICAL)
OPENING_ACT_KINDS = (ShowKind.CONCERT,)
STAGE_FIELDS = ('playwrights', 'directors')
OPENING_ACT_FIELDS = ('opening_acts',)
SHOW_PEOPLE_FIELDS = ('playwrights', 'directors', 'cast_members', 'performers', 'opening_acts')
SHOW_PEOPLE_MAX = 20


class ShowDetails(BaseDetails):
    """A show (decision 33): one work for all its performances, tour included.
    Everything here is optional; the venue lives on each performance."""

    WORK_TYPE = WorkType.SHOW

    work = models.OneToOneField(Work, primary_key=True, on_delete=models.CASCADE, related_name='show_details')
    work_type = models.TextField(default=WorkType.SHOW, db_default=WorkType.SHOW, editable=False)
    kind = models.TextField(_('kind'), choices=ShowKind.choices, null=True, blank=True)
    playwrights = _text_array()
    directors = _text_array()
    cast_members = _text_array()
    performers = _text_array()
    opening_acts = _text_array()
    company = models.TextField(_('company'), null=True, blank=True)
    duration_minutes = models.IntegerField(_('duration (minutes)'), null=True, blank=True)
    # The URL of the show's page (organiser, agenda, ticketing), prefilled from DATAtourisme (#77).
    url = models.TextField(_('URL'), null=True, blank=True)
    # Set by the server only (#77), never by the app: a client could otherwise claim
    # a DATAtourisme event and hijack its deduplication.
    datatourisme_uuid = models.UUIDField(null=True, blank=True, editable=False)
    datatourisme_producer = models.TextField(null=True, blank=True, editable=False)

    class Meta:
        db_table = 'catalog_show_details'
        verbose_name = _('show details')
        constraints = [
            models.CheckConstraint(condition=Q(work_type=WorkType.SHOW), name='catalog_show_details_work_type'),
            models.CheckConstraint(condition=Q(kind__in=ShowKind.values), name='catalog_show_kind_valid'),
            models.CheckConstraint(condition=Q(company__length__lte=200), name='catalog_show_company_length'),
            models.CheckConstraint(condition=Q(duration_minutes__gt=0), name='catalog_show_duration_positive'),
            models.CheckConstraint(condition=Q(url__regex=r'^https?://') & Q(url__length__lte=500),
                                   name='catalog_show_url_format'),
            models.CheckConstraint(
                condition=Q(datatourisme_producer__length__lte=200), name='catalog_show_producer_length',
            ),
            models.CheckConstraint(
                condition=(Q(kind__isnull=True) | Q(kind__in=STAGE_KINDS)
                           | Q(playwrights__len=0, directors__len=0)),
                name='catalog_show_stage_fields',
            ),
            models.CheckConstraint(
                condition=Q(kind__isnull=True) | Q(kind__in=OPENING_ACT_KINDS) | Q(opening_acts__len=0),
                name='catalog_show_concert_fields',
            ),
            models.CheckConstraint(
                condition=Q(**{f'{name}__len__lte': SHOW_PEOPLE_MAX for name in SHOW_PEOPLE_FIELDS}),
                name='catalog_show_people_max',
            ),
            models.UniqueConstraint(fields=['datatourisme_uuid'], name='catalog_show_datatourisme_uniq'),
        ]

    def save(self, *args, **kwargs):
        super().save(*args, **kwargs)
        # OEU-16: its names are suggested right away, whatever saved the show (API, admin).
        NameSuggestion.record(self)

    def cited_names(self) -> list[tuple[str, str]]:
        """(role, name) of every name the show cites, as typed."""
        names = [(role, name) for role, field in NAME_ROLE_FIELDS.items() if field != 'company'
                 for name in getattr(self, field) or []]
        if self.company:
            names.append((NameRole.COMPANY, self.company))
        return names


class NameRole(models.TextChoices):
    """OEU-16: the roles of the predictive input of a show's names."""

    PLAYWRIGHT = 'playwright', _('playwright')
    DIRECTOR = 'director', _('director')
    CAST = 'cast', _('cast member')
    PERFORMER = 'performer', _('performer')
    OPENING_ACT = 'opening_act', _('opening act')
    COMPANY = 'company', _('company')


NAME_ROLE_FIELDS = {
    NameRole.PLAYWRIGHT: 'playwrights', NameRole.DIRECTOR: 'directors', NameRole.CAST: 'cast_members',
    NameRole.PERFORMER: 'performers', NameRole.OPENING_ACT: 'opening_acts', NameRole.COMPANY: 'company',
}


class NameSuggestion(models.Model):
    """OEU-16: a dictionary of the names cited by shows, per role (docs/data-model.md § 5.7).
    Not a table of persons, and nothing links a name to the account that typed it."""

    id = models.BigAutoField(primary_key=True)
    role = models.TextField(_('role'), choices=NameRole.choices)
    name = models.TextField(_('name'))  # as first typed
    name_normalized = models.TextField(editable=False)
    uses = models.IntegerField(_('uses'), default=1, db_default=1)  # shows citing it, recounted every night
    # Moderation: a hidden name is never suggested, and stays hidden through saves and recounts.
    hidden = models.BooleanField(_('hidden'), default=False, db_default=False)

    class Meta:
        db_table = 'catalog_name_suggestion'
        verbose_name = _('name suggestion')
        verbose_name_plural = _('name suggestions')
        constraints = [
            models.CheckConstraint(condition=Q(role__in=NameRole.values), name='catalog_name_suggestion_role'),
            models.CheckConstraint(condition=Q(name__length__gte=1, name__length__lte=200),
                                   name='catalog_name_suggestion_name_length'),
            models.CheckConstraint(condition=Q(uses__gte=0), name='catalog_name_suggestion_uses_min'),
            models.UniqueConstraint(fields=['role', 'name_normalized'], name='catalog_name_suggestion_uniq'),
        ]
        indexes = [
            GinIndex(fields=['name_normalized'], opclasses=['gin_trgm_ops'], name='catalog_name_suggestion_trgm'),
        ]

    def __str__(self):
        return f'{self.name} ({self.role})'

    @classmethod
    def record(cls, details) -> None:
        """Insert the names of a show that are not known yet (ON CONFLICT DO NOTHING):
        `uses` of the known ones is left to the nightly recount."""
        rows, seen = [], set()
        for role, name in details.cited_names():
            name = name.strip()[:200]
            key = (role, normalize_title(name))
            if key[1] and key not in seen:
                seen.add(key)
                rows.append(cls(role=role, name=name, name_normalized=key[1]))
        if rows:
            cls.objects.bulk_create(rows, ignore_conflicts=True)


DETAILS_MODELS = {
    WorkType.BOOK: BookDetails,
    WorkType.FILM: FilmDetails,
    WorkType.SERIES: SeriesDetails,
    WorkType.VIDEO: VideoDetails,
    WorkType.SHOW: ShowDetails,
}
DETAILS_RELATED_NAME = {
    WorkType.BOOK: 'book_details',
    WorkType.FILM: 'film_details',
    WorkType.SERIES: 'series_details',
    WorkType.VIDEO: 'video_details',
    WorkType.SHOW: 'show_details',
}


class Venue(models.Model):
    """Where a performance takes place (docs/data-model.md § 5.5), shared between shows.
    Only the name is required."""

    id = models.UUIDField(primary_key=True, db_default=models.Func(function='uuidv7', output_field=models.UUIDField()))
    name = models.TextField(_('name'))
    name_normalized = models.TextField(editable=False)
    street_address = models.TextField(_('street address'), null=True, blank=True)
    postal_code = models.TextField(_('postal code'), null=True, blank=True)
    city = models.TextField(_('city'), null=True, blank=True)
    insee = models.TextField(_('INSEE code'), null=True, blank=True)
    country = models.TextField(_('country'), null=True, blank=True)
    latitude = models.FloatField(_('latitude'), null=True, blank=True)
    longitude = models.FloatField(_('longitude'), null=True, blank=True)
    website = models.TextField(_('website'), null=True, blank=True)
    datatourisme_uuid = models.UUIDField(null=True, blank=True, editable=False)  # server only, as for a show
    created_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.SET_NULL,
        related_name='+', db_index=False,
    )
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())
    updated_at = models.DateTimeField(auto_now=True, db_default=Now())

    class Meta:
        db_table = 'catalog_venue'
        verbose_name = _('venue')
        verbose_name_plural = _('venues')
        constraints = [
            models.CheckConstraint(condition=Q(name__length__gte=1, name__length__lte=200),
                                   name='catalog_venue_name_length'),
            models.CheckConstraint(condition=Q(street_address__length__lte=300),
                                   name='catalog_venue_street_address_length'),
            models.CheckConstraint(condition=Q(postal_code__regex=VENUE_POSTAL_CODE_REGEX),
                                   name='catalog_venue_postal_code_format'),
            models.CheckConstraint(condition=Q(city__length__lte=200), name='catalog_venue_city_length'),
            models.CheckConstraint(condition=Q(insee__regex=VENUE_INSEE_REGEX), name='catalog_venue_insee_format'),
            models.CheckConstraint(condition=Q(country__regex=r'^[A-Z]{2}$'), name='catalog_venue_country_format'),
            models.CheckConstraint(condition=Q(latitude__gte=-90, latitude__lte=90), name='catalog_venue_latitude_range'),
            models.CheckConstraint(condition=Q(longitude__gte=-180, longitude__lte=180),
                                   name='catalog_venue_longitude_range'),
            models.CheckConstraint(condition=Q(website__regex=r'^https://') & Q(website__length__lte=500),
                                   name='catalog_venue_website_format'),
            models.CheckConstraint(
                condition=Q(latitude__isnull=True, longitude__isnull=True)
                | Q(latitude__isnull=False, longitude__isnull=False),
                name='catalog_venue_geo_pair',
            ),
            models.UniqueConstraint(fields=['datatourisme_uuid'], name='catalog_venue_datatourisme_uniq'),
        ]
        indexes = [
            models.Index(fields=['insee', 'name_normalized'], name='catalog_venue_dedup_idx'),
            GinIndex(fields=['name_normalized'], opclasses=['gin_trgm_ops'], name='catalog_venue_name_trgm'),
            models.Index(fields=['created_by'], name='catalog_venue_created_by_idx'),
        ]

    def __str__(self):
        return f'{self.name} ({self.city})' if self.city else self.name

    def save(self, *args, **kwargs):
        self.name_normalized = normalize_title(self.name)
        if kwargs.get('update_fields') is not None and 'name' in kwargs['update_fields']:
            kwargs['update_fields'] = {*kwargs['update_fields'], 'name_normalized'}
        super().save(*args, **kwargs)


class Performance(models.Model):
    """One performance of a show, in a venue (docs/data-model.md § 5.6). The date and the
    times are optional and local to the venue; the id comes from the app (offline).
    The composite foreign key `(work_id, work_type) → catalog_work (id, type)` is added
    by `RunSQL` in the migration."""

    id = models.UUIDField(primary_key=True)
    work = models.ForeignKey(Work, on_delete=models.CASCADE, related_name='performances', db_index=False)
    work_type = models.TextField(default=WorkType.SHOW, db_default=WorkType.SHOW, editable=False)
    venue = models.ForeignKey(Venue, on_delete=models.RESTRICT, related_name='performances', db_index=False)
    hall = models.TextField(_('hall'), null=True, blank=True)
    starts_on = models.DateField(_('date'), null=True, blank=True)
    starts_at = models.TimeField(_('start time'), null=True, blank=True)
    ends_at = models.TimeField(_('end time'), null=True, blank=True)
    timezone = models.TextField(_('time zone'), default=DEFAULT_TIMEZONE, db_default=DEFAULT_TIMEZONE)
    canceled = models.BooleanField(_('canceled'), default=False, db_default=False)
    created_by = models.ForeignKey(
        settings.AUTH_USER_MODEL, null=True, blank=True, on_delete=models.SET_NULL,
        related_name='+', db_index=False,
    )
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())

    class Meta:
        db_table = 'catalog_show_performance'
        verbose_name = _('performance')
        verbose_name_plural = _('performances')
        ordering = [models.F('starts_on').asc(nulls_last=True), models.F('starts_at').asc(nulls_last=True), 'id']
        constraints = [
            models.CheckConstraint(condition=Q(work_type=WorkType.SHOW), name='catalog_show_performance_work_type'),
            models.CheckConstraint(condition=Q(hall__length__lte=200), name='catalog_show_performance_hall_length'),
            models.CheckConstraint(condition=Q(timezone__length__lte=64), name='catalog_show_performance_tz_length'),
            models.CheckConstraint(condition=Q(starts_at__isnull=True) | Q(starts_on__isnull=False),
                                   name='catalog_show_performance_time_needs_date'),
            models.CheckConstraint(condition=Q(ends_at__isnull=True) | Q(starts_at__isnull=False),
                                   name='catalog_show_performance_end_needs_start'),
            # Target of the composite foreign key of the entries (§ 6.1).
            models.UniqueConstraint(fields=['id', 'work'], name='catalog_show_performance_id_work_uniq'),
            models.UniqueConstraint(fields=['work', 'venue', 'starts_on', 'starts_at'], nulls_distinct=False,
                                    name='catalog_show_performance_uniq'),
        ]
        indexes = [
            models.Index(fields=['work', 'starts_on'], name='catalog_perf_work_idx'),
            models.Index(fields=['venue', 'starts_on'], name='catalog_perf_venue_idx'),
            models.Index(fields=['created_by'], name='catalog_perf_creator_idx'),
        ]

    def __str__(self):
        when = self.starts_on.isoformat() if self.starts_on else '?'
        return f'{self.work_id} @ {self.venue_id} on {when}'


class ArtworkKind(models.TextChoices):
    COVER = 'cover', _('cover')
    POSTER = 'poster', _('poster')


class ArtworkStatus(models.TextChoices):
    PENDING = 'pending', _('pending')
    OK = 'ok', _('ok')
    NONE = 'none', _('none')
    ERROR = 'error', _('error')


# DATAtourisme gives no artwork in v1 (OEU-19): a show's poster is uploaded.
ARTWORK_PROVIDERS = [*(s for s in EXTERNAL_SOURCES if s != Source.DATATOURISME), 'upload']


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
    # Issue #174: tries of a work without artwork after the first fetch, and the next one.
    retries = models.IntegerField(default=0, db_default=0)
    next_fetch_at = models.DateTimeField(null=True, blank=True)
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
            models.CheckConstraint(condition=Q(retries__gte=0), name='catalog_artwork_retries_positive'),
            models.CheckConstraint(
                condition=~Q(status=ArtworkStatus.OK) | Q(next_fetch_at__isnull=True),
                name='catalog_artwork_ok_not_scheduled',
            ),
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
            models.Index(
                fields=['next_fetch_at'], name='catalog_artwork_later_idx', condition=Q(next_fetch_at__isnull=False),
            ),
        ]

    def __str__(self):
        return f'{self.kind} {self.work_id} ({self.status})'


class LookupCache(models.Model):
    """Raw provider answers kept 30 days, 24 hours when empty (docs/data-model.md § 5.4)."""

    work_type = models.TextField(choices=WorkType.choices)
    provider = models.TextField()
    query_key = models.TextField()
    payload = models.JSONField()
    fetched_at = models.DateTimeField(db_default=Now())
    # Issue #88: no result in the answer (404, empty list): kept a shorter time.
    empty = models.BooleanField(default=False, db_default=False)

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


def work_related(prefix: str = '') -> tuple[str, ...]:
    """`select_related` names that load a work with its artwork and the details of every
    type; `prefix` is the path to the work (`'work__'` from an entry)."""
    return tuple(f'{prefix}{name}' for name in ('artwork', *DETAILS_RELATED_NAME.values()))


def work_prefetch(prefix: str = '') -> Prefetch:
    """`prefetch_related` of a show's performances with their venues (decision 33)."""
    return Prefetch(f'{prefix}performances', queryset=Performance.objects.select_related('venue'))
