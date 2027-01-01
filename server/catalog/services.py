"""Catalogue workflows: lookup, creation without duplicates, artwork."""
import logging
import math
import secrets
from collections import Counter
from dataclasses import dataclass, field
from datetime import timedelta

from django.conf import settings
from django.contrib.postgres.search import TrigramSimilarity
from django.db import IntegrityError, transaction
from django.db.models import F, Q
from django.utils import timezone

from vulubu import images

from .models import (
    DETAILS_MODELS, DETAILS_RELATED_NAME, OPENING_ACT_FIELDS, OPENING_ACT_KINDS, STAGE_FIELDS, STAGE_KINDS,
    Artwork, ArtworkStatus, BookDetails, NameSuggestion, Performance, ShowDetails, Source, Venue, VideoDetails, Work,
    WorkType, artwork_kind, work_prefetch,
)
from .normalize import normalize_title
from .providers import registry
from .providers.base import Candidate
from .providers.http import ProviderError, ProviderUnavailable, download

logger = logging.getLogger(__name__)

# External identifiers used to find a work already in the catalogue (OEU-5),
# most reliable first (specifications.md § 3.2).
DEDUP_FIELDS = {
    WorkType.BOOK: ['isbn13', 'openlibrary_id', 'googlebooks_id', 'bnf_id'],
    WorkType.FILM: ['tmdb_id', 'imdb_id'],
    WorkType.SERIES: ['tmdb_id', 'imdb_id', 'tvmaze_id'],
    WorkType.VIDEO: [],  # (platform, video_id) together: see find_existing
    # Set by the server only (#77); a show typed by hand is deduplicated by the app,
    # with the user's confirmation (specifications.md § 3.2).
    WorkType.SHOW: ['datatourisme_uuid'],
}


# ── Lookup (OEU-1, OEU-2, OEU-6) ───────────────────────────────────

@dataclass
class LookupResult:
    local: list = field(default_factory=list)
    external: list = field(default_factory=list)   # Candidate, with .work_id set when already catalogued
    provider: str | None = None
    providers_failed: bool = False


def _with_details(queryset, work_type):
    queryset = queryset.select_related(DETAILS_RELATED_NAME[work_type], 'artwork')
    return queryset.prefetch_related(work_prefetch()) if work_type == WorkType.SHOW else queryset


def search_local(work_type: str, query: str | None = None, isbn13: str | None = None, limit: int = 10):
    works = _with_details(Work.objects.filter(type=work_type), work_type)
    if isbn13:
        return list(works.filter(book_details__isbn13=isbn13)[:limit])
    normalized = normalize_title(query or '')
    if not normalized:
        return []
    return list(
        works.filter(Q(title_normalized__trigram_similar=normalized) | Q(title_normalized__contains=normalized))
        .annotate(similarity=TrigramSimilarity('title_normalized', normalized))
        .order_by('-similarity', 'title_normalized')[:limit]
    )


def find_existing(work_type: str, details: dict) -> Work | None:
    """The catalogued work sharing an external identifier with `details`."""
    model = DETAILS_MODELS[work_type]
    if work_type == WorkType.VIDEO:
        row = (VideoDetails.objects.filter(platform=details.get('platform'), video_id=details.get('video_id'))
               .select_related('work').first())
        return row.work if row else None
    for name in DEDUP_FIELDS[work_type]:
        value = details.get(name)
        if value:
            row = model.objects.filter(**{name: value}).select_related('work').first()
            if row:
                return row.work
    return None


def lookup(work_type: str, query: str | None = None, author: str | None = None,
           isbn13: str | None = None, language: str = 'fr') -> LookupResult:
    """Search the local catalogue, then the providers of the type in order."""
    result = LookupResult(local=search_local(work_type, query, isbn13, settings.CATALOG_LOOKUP_MAX_RESULTS))
    for provider in registry.chain(work_type):
        try:
            if isbn13:
                candidates = provider.search_isbn(isbn13, language)
            else:
                candidates = provider.search(query, author, language)
        except ProviderError as exc:
            logger.warning('lookup %s failed at %s: %s', work_type, provider.key, exc)
            result.providers_failed = True
            continue
        if candidates:
            for candidate in candidates:
                existing = find_existing(work_type, candidate.details)
                candidate.work_id = existing.pk if existing else None
            result.external = candidates
            result.provider = provider.name
            result.providers_failed = False
            break
    return result


def search_local_shows(query: str, city: str, limit: int = 10) -> list[Work]:
    """Catalogued shows whose title looks like `query` and with a performance in the town
    (its name without case nor accents, or its INSEE code), among the best title matches."""
    town = normalize_title(city)
    shows = search_local(WorkType.SHOW, query, limit=SHOW_LOCAL_CANDIDATES)
    return [work for work in shows
            if any(p.venue.insee == city or normalize_title(p.venue.city or '') == town
                   for p in work.performances.all())][:limit]


SHOW_LOCAL_CANDIDATES = 50


def lookup_show(query: str, city: str, language: str = 'fr') -> LookupResult:
    """OEU-14: the local catalogue, then DATAtourisme, by a part of the title and a town. Each
    DATAtourisme performance comes with the known venue at its place, if any (OEU-17)."""
    result = LookupResult(local=search_local_shows(query, city, settings.CATALOG_LOOKUP_MAX_RESULTS))
    for provider in registry.chain(WorkType.SHOW):
        try:
            candidates = provider.search_show(query, city, language)
        except ProviderError as exc:
            # Not retried during the request (rule 5): the local results answer alone.
            logger.warning('show lookup failed at %s: %s', provider.key, exc)
            result.providers_failed = True
            continue
        for candidate in candidates:
            existing = find_existing(WorkType.SHOW, candidate.details)
            candidate.work_id = existing.pk if existing else None
            for performance in candidate.performances:
                venue = _venue_at(performance['place'])
                performance['venue_id'] = venue.pk if venue else None
        result.external = candidates
        result.provider = provider.name
        result.providers_failed = False
        break
    return result


def _venue_at(place: dict | None) -> Venue | None:
    if not place or not place.get('insee') or place.get('latitude') is None:
        return None
    return nearby_venue(place['insee'], place['latitude'], place['longitude'])


def claim_datatourisme(uuid: str, details: dict) -> dict | None:
    """Issue #77: keep the DATAtourisme record a show form was filled from, once checked.

    An already catalogued record needs no check: `create_work` returns its show. Otherwise
    the record is read again (often from the cache of the search) and must be a show; then
    its uuid and producer go into `details`, and the user's own values are kept. When
    DATAtourisme cannot be reached, the show is created without it: nobody is blocked, and
    a duplicate is merged from the admin. Returns the record, or None.
    """
    if find_existing(WorkType.SHOW, {'datatourisme_uuid': uuid}):
        details['datatourisme_uuid'] = uuid
        return None
    provider = registry.by_source(WorkType.SHOW, Source.DATATOURISME)
    if provider is None or not provider.is_configured():
        return None
    try:
        record = provider.record(uuid)
    except ProviderError as exc:
        logger.warning('DATAtourisme record %s not checked: %s', uuid, exc)
        return None
    candidate = provider.candidate(record, 'fr') if record else None
    if candidate is None:
        logger.info('DATAtourisme record %s refused: not found or not a show', uuid)
        return None
    details['datatourisme_uuid'] = uuid
    details['datatourisme_producer'] = candidate.details['datatourisme_producer']
    return record


def link_venues(work: Work, record: dict) -> None:
    """Issue #77: a venue of the show without DATAtourisme record, in the town of the record's
    place and 100 m away from it at most, keeps the record that gave its address."""
    from .providers.shows import DatatourismeProvider

    place = DatatourismeProvider.place(record)
    uuid = record.get('uuid')
    if not place or not place.get('insee') or place.get('latitude') is None or not uuid:
        return
    if Venue.objects.filter(datatourisme_uuid=uuid).exists():
        return
    for performance in work.performances.select_related('venue'):
        venue = performance.venue
        if (venue.datatourisme_uuid is None and venue.insee == place['insee'] and venue.latitude is not None
                and distance_meters(venue.latitude, venue.longitude, place['latitude'], place['longitude'])
                <= NEARBY_METERS):
            try:
                with transaction.atomic():
                    Venue.objects.filter(pk=venue.pk, datatourisme_uuid__isnull=True).update(datatourisme_uuid=uuid)
            except IntegrityError:
                pass  # taken meanwhile by another venue
            return


def lookup_video(platform: str, video_id: str, language: str = 'fr') -> LookupResult:
    """Issue #17: a video already in the catalogue, else the platform's answer."""
    existing = find_existing(WorkType.VIDEO, {'platform': platform, 'video_id': video_id})
    if existing is not None:
        work = _with_details(Work.objects.filter(pk=existing.pk), WorkType.VIDEO).get()
        return LookupResult(local=[work], provider=platform)
    result = LookupResult(provider=platform)
    try:
        candidate = registry.by_source(WorkType.VIDEO, platform).details(video_id, language)
    except ProviderError as exc:
        logger.warning('video lookup failed at %s: %s', platform, exc)
        result.providers_failed = True
        return result
    if candidate is not None:
        candidate.work_id = None
        result.external = [candidate]
    return result


# ── Creation (OEU-4, OEU-5) ────────────────────────────────────────

class WorkConflict(Exception):
    """The client-chosen id is already used by a work of another type."""


@transaction.atomic
def _insert(work_type: str, common: dict, details: dict, user, artwork_provider=None, artwork_url=None,
            work_id=None, performances=()) -> Work:
    work = Work(type=work_type, created_by=user, **common)
    if work_id:
        work.pk = work_id
    work.save(force_insert=True)
    model = DETAILS_MODELS[work_type]
    model.objects.create(work=work, **details)
    if work_type == WorkType.VIDEO:
        return work  # the thumbnail is the platform's link (issue #17): nothing to fetch
    if work_type == WorkType.SHOW:
        for values in performances:
            add_performance(work, values, user)
        return work  # no artwork provider for a show in v1: generated or uploaded (OEU-19)
    Artwork.objects.create(
        work=work, kind=artwork_kind(work_type),
        provider=artwork_provider, source_url=artwork_url,
    )
    transaction.on_commit(lambda: schedule_artwork(work.pk))
    return work


def create_work(work_type: str, common: dict, details: dict, user, *, artwork_provider=None,
                artwork_url=None, work_id=None, performances=()) -> tuple[Work, bool]:
    """Create a work, or return the catalogued one with the same identifier.

    Returns (work, created). Two concurrent creations of the same work end on
    the unique indexes of the details tables: the loser gets the winner's row.
    A show comes with its performances (decision 33); when the show already exists
    (same id sent again by the sync, or same DATAtourisme event), the new ones are added.
    """
    existing = None
    if work_id:
        existing = Work.objects.filter(pk=work_id).first()
        if existing and existing.type != work_type:
            raise WorkConflict(work_id)
    existing = existing or find_existing(work_type, details)
    if existing is None:
        try:
            return _insert(work_type, common, details, user, artwork_provider, artwork_url, work_id,
                           performances), True
        except IntegrityError:
            existing = find_existing(work_type, details)
            if existing is None:
                raise
    for values in performances:
        add_performance(existing, values, user)
    return existing, False


def create_from_candidate(candidate: Candidate, user, isbn13: str | None = None) -> tuple[Work, bool]:
    details = dict(candidate.details)
    if isbn13 and candidate.type == WorkType.BOOK:
        from .normalize import isbn13_to_10
        details['isbn13'], details['isbn10'] = isbn13, isbn13_to_10(isbn13)
    common = {
        'title': candidate.title,
        'original_title': candidate.original_title,
        'year': candidate.year,
        'original_language': candidate.original_language,
        'genres': candidate.genres,
        'synopsis': candidate.synopsis,
        'source': candidate.source,
    }
    return create_work(
        candidate.type, common, details, user,
        artwork_provider=candidate.source if candidate.artwork_url else None,
        artwork_url=candidate.artwork_url,
    )


def fetch_candidate(work_type: str, source: str, external_id: str, language: str = 'fr') -> Candidate | None:
    provider = registry.by_source(work_type, source)
    if provider is None or not provider.is_configured():
        return None
    return provider.details(external_id, language)


# ── Artwork (VIS-1, VIS-2) ─────────────────────────────────────────

def schedule_artwork(work_id, delay: int | None = None) -> None:
    from procrastinate.exceptions import AlreadyEnqueued

    from .tasks import fetch_artwork

    options = {'queueing_lock': f'artwork:{work_id}'}
    if delay:
        options['schedule_in'] = {'seconds': delay}
    try:
        fetch_artwork.configure(**options).defer(work_id=str(work_id))
    except AlreadyEnqueued:
        pass


class ArtworkOutcome:
    DONE = 'done'
    RETRY = 'retry'


def _store_image(artwork: Artwork, data: bytes, provider: str, url: str | None) -> None:
    image = images.open_image(data)
    full, width, height = images.reencode(image, settings.ARTWORK_MAX_WIDTH)
    thumb, _w, _h = images.reencode(image, settings.ARTWORK_THUMBNAIL_WIDTH)
    digest = images.sha256(full)
    artwork.image = images.store(f'artwork/{digest}.webp', full)
    artwork.thumbnail = images.store(f'artwork/{digest}-{settings.ARTWORK_THUMBNAIL_WIDTH}.webp', thumb)
    artwork.content_sha256 = digest
    artwork.width, artwork.height = width, height
    artwork.status = ArtworkStatus.OK
    artwork.provider = provider
    artwork.source_url = url
    artwork.last_error = None
    artwork.fetched_at = timezone.now()
    artwork.next_fetch_at = None


def _urls_to_try(artwork: Artwork, language: str):
    """(provider, url) pairs: the URL found at creation, then each provider of the chain."""
    seen = set()
    if artwork.source_url and artwork.provider:
        seen.add(artwork.source_url)
        yield artwork.provider, artwork.source_url
    providers = registry.chain(artwork.work.type)
    for find in ('artwork_url', 'fallback_artwork_url'):
        for provider in providers:
            url = getattr(provider, find)(artwork.work, language)
            if url and url not in seen:
                seen.add(url)
                yield provider.name, url


def fetch_artwork(work_id, language: str = 'fr') -> tuple[str, int | None]:
    """Try the providers of the work's type in order (specifications.md § 3.4).

    Returns (outcome, delay): RETRY with a delay when a provider was
    temporarily unavailable and nothing was found, DONE otherwise.
    """
    artwork = Artwork.objects.select_related('work').filter(work_id=work_id).first()
    if artwork is None or artwork.status == ArtworkStatus.OK:
        return ArtworkOutcome.DONE, None
    artwork.attempts += 1
    transient, error = None, None
    try:
        for provider, url in _urls_to_try(artwork, language):
            try:
                data = download(url, settings.ARTWORK_MAX_DOWNLOAD_BYTES)
                if len(data) < settings.ARTWORK_MIN_BYTES:
                    continue  # 404 or placeholder pixel
                _store_image(artwork, data, provider, url)
                break
            except ProviderUnavailable as exc:
                transient = transient or exc
            except (ProviderError, images.InvalidImage) as exc:
                error = error or exc
    except ProviderUnavailable as exc:   # while asking a provider for the URL
        transient = transient or exc
    except ProviderError as exc:
        error = error or exc

    outcome, delay = ArtworkOutcome.DONE, None
    if artwork.status != ArtworkStatus.OK:
        if transient and artwork.attempts < settings.ARTWORK_MAX_TRANSIENT_ATTEMPTS:
            artwork.status, artwork.last_error = ArtworkStatus.PENDING, str(transient)[:1000]
            outcome, delay = ArtworkOutcome.RETRY, transient.retry_after or settings.ARTWORK_RETRY_DELAY
        elif error and artwork.attempts < settings.ARTWORK_MAX_ATTEMPTS:
            artwork.status, artwork.last_error = ArtworkStatus.PENDING, str(error)[:1000]
            outcome, delay = ArtworkOutcome.RETRY, settings.ARTWORK_RETRY_DELAY
        elif transient or error:
            artwork.status, artwork.last_error = ArtworkStatus.ERROR, str(transient or error)[:1000]
        else:
            artwork.status, artwork.last_error = ArtworkStatus.NONE, None
        if artwork.status in (ArtworkStatus.NONE, ArtworkStatus.ERROR):
            _schedule_later(artwork)
    artwork.save()
    return outcome, delay


def _schedule_later(artwork: Artwork) -> None:
    """Issue #174: providers get artwork weeks after a work appears, and the chain may grow.
    Try again after each delay of ARTWORK_LATER_DELAYS, at a random time of that day so that
    the tries never gather on the same hour; then never again."""
    from procrastinate.exceptions import AlreadyEnqueued

    from .tasks import retry_artwork

    delays = settings.ARTWORK_LATER_DELAYS
    if artwork.retries >= len(delays) or (artwork.next_fetch_at and artwork.next_fetch_at > timezone.now()):
        return  # no try left, or one already scheduled
    day = timezone.localtime() + timedelta(days=delays[artwork.retries])
    when = day.replace(hour=secrets.randbelow(24), minute=secrets.randbelow(60),
                       second=secrets.randbelow(60), microsecond=0)
    try:
        retry_artwork.configure(queueing_lock=f'artwork-later:{artwork.work_id}',
                                schedule_at=when).defer(work_id=str(artwork.work_id))
    except AlreadyEnqueued:
        return
    artwork.next_fetch_at = when


def retry_artwork(work_id) -> tuple[str, int | None]:
    """A scheduled later try (issue #174): a work that still has no artwork is fetched again,
    with a fresh count of attempts. An artwork found or uploaded meanwhile is never touched."""
    tried = Artwork.objects.filter(work_id=work_id, status__in=[ArtworkStatus.NONE, ArtworkStatus.ERROR]).update(
        retries=F('retries') + 1, attempts=0, next_fetch_at=None, updated_at=timezone.now(),
    )
    if not tried:
        return ArtworkOutcome.DONE, None
    return fetch_artwork(work_id)


# ── Publisher and collection of a book (issue #39) ────────────────

BOOK_FILLABLE = ('publisher', 'collection', 'kind')


class NotABook(Exception):
    """Only a book has a publisher and a collection."""


class NotAllowed(Exception):
    """Only a user with an entry for the work, or staff, may fill them."""


class AlreadySet(Exception):
    """A user fills an empty field; replacing a value is for staff."""

    def __init__(self, fields):
        super().__init__(fields)
        self.fields = fields


@transaction.atomic
def fill_book_details(user, work: Work, values: dict) -> Work:
    """Fill the missing publisher or collection of a shared book. Staff may replace
    or clear a value; a user only fills an empty one, and only for a book in their list."""
    from entries.models import Entry

    if work.type != WorkType.BOOK:
        raise NotABook()
    if not user.is_staff and not Entry.objects.filter(user=user, work=work, deleted_at__isnull=True).exists():
        raise NotAllowed()
    details = BookDetails.objects.select_for_update().filter(work=work).first() or BookDetails(work=work)
    values = {name: (values[name] or '').strip() or None for name in BOOK_FILLABLE if name in values}
    if not user.is_staff:
        taken = sorted(name for name, value in values.items()
                       if value is not None and getattr(details, name) and getattr(details, name) != value)
        if taken:
            raise AlreadySet(taken)
        # A user never clears a field.
        values = {name: value for name, value in values.items() if value is not None}
    for name, value in values.items():
        setattr(details, name, value)
    details.save()
    work.save(update_fields=['updated_at'])
    logger.info('book details of %s filled by %s: %s', work.pk, user.pk, sorted(values))
    return Work.objects.select_related('artwork', 'book_details').get(pk=work.pk)


# ── Videos: the nightly check (issue #17) ─────────────────────────

def check_videos(limit: int | None = None) -> dict:
    """Check the videos checked longest ago: mark those the platform no longer shows
    (deleted or private) as unavailable, clear the mark of those that came back, and
    complete a YouTube video created without its duration (no key or no quota then)."""
    from django.db.models import F

    counts = {'checked': 0, 'unavailable': 0, 'back': 0, 'completed': 0, 'skipped': 0}
    rows = (VideoDetails.objects.select_related('work')
            .order_by(F('checked_at').asc(nulls_first=True))[:limit or settings.VIDEO_CHECK_BATCH])
    for row in rows:
        provider = registry.by_source(WorkType.VIDEO, row.platform)
        try:
            present = provider.exists(row.video_id)
        except ProviderUnavailable as exc:
            # Platform down or rate limited: this video keeps its place for the next run.
            logger.info('video check of %s skipped: %s', row.work_id, exc)
            counts['skipped'] += 1
            continue
        except ProviderError as exc:
            logger.warning('video check of %s failed: %s', row.work_id, exc)
            present = None
        row.checked_at = timezone.now()
        if present is False and row.unavailable_at is None:
            row.unavailable_at = row.checked_at
            counts['unavailable'] += 1
        elif present and row.unavailable_at is not None:
            row.unavailable_at = None
            counts['back'] += 1
        if present and row.duration_seconds is None and hasattr(provider, 'complete'):
            counts['completed'] += _complete_video(row, provider)
        row.save()
        counts['checked'] += 1
    return counts


def _complete_video(row: VideoDetails, provider) -> int:
    try:
        candidate = provider.complete(row.video_id)
    except ProviderError as exc:
        logger.info('video %s not completed: %s', row.work_id, exc)
        return 0
    if candidate is None:
        return 0
    details = candidate.details
    row.duration_seconds = details['duration_seconds']
    row.published_on = details['published_on'] or row.published_on
    row.channel = row.channel or details['channel']
    row.thumbnail_url = row.thumbnail_url or details['thumbnail_url']
    if row.work.year is None and candidate.year:
        row.work.year = candidate.year
        row.work.save(update_fields=['year', 'updated_at'])
    return 1 if row.duration_seconds else 0


# ── Shows: venues and performances (decision 33) ──────────────────

class PerformanceConflict(Exception):
    """The client-chosen id is already used by a performance of another show."""


class LastPerformance(Exception):
    """A show keeps at least one performance."""


class NotAShow(Exception):
    """Only a show has performances and credits."""


class NotForKind(Exception):
    """Playwrights and directors, or opening acts, given to a show of another kind."""

    def __init__(self, fields):
        super().__init__(fields)
        self.fields = fields


CREATED, REPLAYED, DUPLICATE = 'created', 'replayed', 'duplicate'


def _same_performance(work, values) -> Performance | None:
    # `field=None` is `IS NULL` in Django: two undated performances in the same venue
    # are the same one, as the NULLS NOT DISTINCT unique constraint says.
    return Performance.objects.filter(
        work=work, venue=values['venue'], starts_on=values.get('starts_on'), starts_at=values.get('starts_at'),
    ).first()


def add_performance(work: Work, values: dict, user) -> tuple[Performance, str]:
    """Add a performance to a show, idempotent on its id (sent again by the sync).

    Returns (performance, outcome): CREATED; REPLAYED when this id exists for this show;
    DUPLICATE when the show already has a performance in this venue at this date and time.
    """
    if work.type != WorkType.SHOW:
        raise NotAShow()
    existing = Performance.objects.filter(pk=values['id']).first()
    if existing is not None:
        if existing.work_id != work.pk:
            raise PerformanceConflict(values['id'])
        return existing, REPLAYED
    same = _same_performance(work, values)
    if same is not None:
        return same, DUPLICATE
    fields = {name: values[name] for name in ('venue', 'hall', 'starts_on', 'starts_at', 'ends_at', 'timezone')
              if name in values}
    try:
        with transaction.atomic():
            performance = Performance.objects.create(id=values['id'], work=work, created_by=user, **fields)
    except IntegrityError:
        # A concurrent request inserted the same id or the same (venue, date, time).
        existing = Performance.objects.filter(pk=values['id']).first() or _same_performance(work, values)
        if existing is None or existing.work_id != work.pk:
            raise PerformanceConflict(values['id']) from None
        return existing, REPLAYED if existing.pk == values['id'] else DUPLICATE
    Work.objects.filter(pk=work.pk).update(updated_at=timezone.now())
    return performance, CREATED


def can_edit_performance(user, performance: Performance) -> bool:
    return user.is_staff or (performance.created_by_id is not None and performance.created_by_id == user.pk)


@transaction.atomic
def update_performance(user, performance: Performance, values: dict) -> Performance:
    """Change one of my performances (or any, for staff): venue, hall, date, times, canceled."""
    if not can_edit_performance(user, performance):
        raise NotAllowed()
    for name, value in values.items():
        setattr(performance, name, value)
    try:
        with transaction.atomic():
            performance.save()
    except IntegrityError:
        raise PerformanceConflict(performance.pk) from None  # now the same as another performance
    Work.objects.filter(pk=performance.work_id).update(updated_at=timezone.now())
    logger.info('performance %s changed by %s: %s', performance.pk, user.pk, sorted(values))
    return performance


@transaction.atomic
def delete_performance(user, performance: Performance) -> None:
    """Delete one of my performances (or any, for staff); the entries that cited it keep
    their show, without performance (ON DELETE SET NULL (performance_id))."""
    if not can_edit_performance(user, performance):
        raise NotAllowed()
    # Lock the show's performances so that two deletions cannot remove the last two.
    others = (Performance.objects.select_for_update().filter(work_id=performance.work_id)
              .exclude(pk=performance.pk))
    if not list(others.values_list('pk', flat=True)):
        raise LastPerformance()
    performance.delete()
    Work.objects.filter(pk=performance.work_id).update(updated_at=timezone.now())
    logger.info('performance %s deleted by %s', performance.pk, user.pk)


def create_venue(values: dict, user, venue_id=None) -> tuple[Venue, bool]:
    """Create a venue (OEU-17), idempotent on the id chosen by the app."""
    if venue_id:
        existing = Venue.objects.filter(pk=venue_id).first()
        if existing is not None:
            return existing, False
    venue = Venue(created_by=user, **values)
    if venue_id:
        venue.pk = venue_id
    try:
        with transaction.atomic():
            venue.save(force_insert=True)
    except IntegrityError:
        existing = Venue.objects.filter(pk=venue_id).first() if venue_id else None
        if existing is None:
            raise
        return existing, False
    return venue, True


def search_venues(query: str, city: str | None = None, limit: int = 10) -> list[Venue]:
    """Known venues whose name looks like `query` (OEU-17), in a town if given."""
    normalized = normalize_title(query)
    if not normalized:
        return []
    venues = (Venue.objects.filter(
        Q(name_normalized__trigram_similar=normalized) | Q(name_normalized__contains=normalized))
        .annotate(similarity=TrigramSimilarity('name_normalized', normalized))
        .order_by('-similarity', 'name_normalized'))
    if not city:
        return list(venues[:limit])
    # A town by its INSEE code, or by its name without case nor accents (`normalize_title`,
    # in Python: the database has no unaccent), among the best name matches.
    town = city.strip()
    return [venue for venue in venues[:VENUE_CANDIDATES]
            if venue.insee == town or normalize_title(venue.city or '') == normalize_title(town)][:limit]


VENUE_CANDIDATES = 200


SHOW_FILLABLE = ('playwrights', 'directors', 'cast_members', 'performers', 'opening_acts', 'company', 'url')
SHOW_TEXT_FIELDS = ('company', 'url')


@transaction.atomic
def fill_show_details(user, work: Work, values: dict) -> Work:
    """OEU-18: fill the empty credits of a shared show. Staff may replace or clear them;
    a user only fills an empty field, and only for a show in their list (as OEU-10)."""
    from entries.models import Entry

    if work.type != WorkType.SHOW:
        raise NotAShow()
    if not user.is_staff and not Entry.objects.filter(user=user, work=work, deleted_at__isnull=True).exists():
        raise NotAllowed()
    details = ShowDetails.objects.select_for_update().filter(work=work).first() or ShowDetails(work=work)
    values = {name: values[name] for name in SHOW_FILLABLE if name in values}
    for name in SHOW_TEXT_FIELDS:
        if name in values:
            values[name] = (values[name] or '').strip() or None
    if not user.is_staff:
        taken = sorted(name for name, value in values.items()
                       if value and getattr(details, name) and getattr(details, name) != value)
        if taken:
            raise AlreadySet(taken)
        values = {name: value for name, value in values.items() if value}  # a user never clears a field
    if details.kind:
        wrong = []
        for fields, kinds in ((STAGE_FIELDS, STAGE_KINDS), (OPENING_ACT_FIELDS, OPENING_ACT_KINDS)):
            if details.kind not in kinds:
                wrong += [name for name in fields if values.get(name)]
        if wrong:
            raise NotForKind(sorted(wrong))
    for name, value in values.items():
        setattr(details, name, value if value is not None or name in SHOW_TEXT_FIELDS else [])
    details.save()
    work.save(update_fields=['updated_at'])
    logger.info('show credits of %s filled by %s: %s', work.pk, user.pk, sorted(values))
    return Work.objects.select_related('artwork', 'show_details').prefetch_related(work_prefetch()).get(pk=work.pk)


# ── Predictive input (OEU-16, OEU-17) ──────────────────────────────

NAME_SUGGESTIONS = 10


def suggest_names(role: str, query: str, limit: int = NAME_SUGGESTIONS) -> list[NameSuggestion]:
    """The known names of a role that look like `query` (OEU-16): the most similar, then the
    most cited, plus those that start with it (a trigram misses a 2-character query)."""
    normalized = normalize_title(query)
    if not normalized:
        return []
    names = (NameSuggestion.objects
             .filter(role=role, hidden=False)
             .filter(Q(name_normalized__trigram_similar=normalized) | Q(name_normalized__startswith=normalized))
             .annotate(similarity=TrigramSimilarity('name_normalized', normalized))
             .order_by('-similarity', '-uses', 'name_normalized'))
    return list(names[:limit])


@transaction.atomic
def recount_names() -> dict:
    """Every night (OEU-16): `uses` is recounted from the shows, the names no show cites any
    more are deleted (except the hidden ones, so that they stay hidden), and the cited names
    missing from the dictionary (a show saved before it, a raw SQL change) are added."""
    counts, spelling = Counter(), {}
    for details in ShowDetails.objects.only(*NAME_FIELDS).iterator(chunk_size=2000):
        keys = set()
        for role, name in details.cited_names():
            name = name.strip()[:200]
            key = (role, normalize_title(name))
            if key[1]:
                keys.add(key)
                spelling.setdefault(key, name)
        counts.update(keys)
    known = {(row.role, row.name_normalized): row for row in NameSuggestion.objects.select_for_update()}
    changed = []
    for key, row in known.items():
        if row.uses != counts.get(key, 0):
            row.uses = counts.get(key, 0)
            changed.append(row)
    NameSuggestion.objects.bulk_update(changed, ['uses'], batch_size=1000)
    deleted, _ = NameSuggestion.objects.filter(uses=0, hidden=False).delete()
    missing = [NameSuggestion(role=role, name=spelling[(role, normalized)], name_normalized=normalized,
                              uses=counts[(role, normalized)])
               for role, normalized in counts.keys() - known.keys()]
    NameSuggestion.objects.bulk_create(missing, ignore_conflicts=True, batch_size=1000)
    outcome = {'updated': len(changed), 'deleted': deleted, 'added': len(missing)}
    logger.info('name suggestions recounted: %s', outcome)
    return outcome


NAME_FIELDS = ('work_id', 'playwrights', 'directors', 'cast_members', 'performers', 'opening_acts', 'company')
NEARBY_METERS = 100
EARTH_RADIUS_METERS = 6_371_000


def distance_meters(lat1, lon1, lat2, lon2) -> float:
    """Great-circle distance (haversine): enough at the scale of a town."""
    phi1, phi2 = math.radians(lat1), math.radians(lat2)
    dphi, dlambda = phi2 - phi1, math.radians(lon2 - lon1)
    a = math.sin(dphi / 2) ** 2 + math.cos(phi1) * math.cos(phi2) * math.sin(dlambda / 2) ** 2
    return 2 * EARTH_RADIUS_METERS * math.asin(math.sqrt(a))


def nearby_venue(insee: str, latitude: float, longitude: float) -> Venue | None:
    """OEU-17: the known venue of the town closest to a point, 100 m away at most. A town has
    few venues: the distance is computed here, without PostGIS."""
    best, best_distance = None, NEARBY_METERS
    for venue in Venue.objects.filter(insee=insee, latitude__isnull=False, longitude__isnull=False):
        distance = distance_meters(latitude, longitude, venue.latitude, venue.longitude)
        if distance <= best_distance:
            best, best_distance = venue, distance
    return best
