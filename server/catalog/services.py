"""Catalogue workflows: lookup, creation without duplicates, artwork."""
import logging
from dataclasses import dataclass, field

from django.conf import settings
from django.contrib.postgres.search import TrigramSimilarity
from django.db import IntegrityError, transaction
from django.db.models import Q
from django.utils import timezone

from vulubu import images

from .models import (
    DETAILS_MODELS, DETAILS_RELATED_NAME, Artwork, ArtworkStatus, BookDetails, VideoDetails, Work, WorkType,
    artwork_kind,
)
from .normalize import normalize_title
from .providers import registry
from .providers.base import Candidate
from .providers.http import ProviderError, ProviderUnavailable, download

logger = logging.getLogger(__name__)

# External identifiers used to find a work already in the catalogue (OEU-5),
# most reliable first (specifications.md § 3.2).
DEDUP_FIELDS = {
    WorkType.BOOK: ['isbn13', 'openlibrary_id', 'googlebooks_id'],
    WorkType.FILM: ['tmdb_id', 'imdb_id'],
    WorkType.SERIES: ['tmdb_id', 'imdb_id', 'tvmaze_id'],
    WorkType.VIDEO: [],  # (platform, video_id) together: see find_existing
}


# ── Lookup (OEU-1, OEU-2, OEU-6) ───────────────────────────────────

@dataclass
class LookupResult:
    local: list = field(default_factory=list)
    external: list = field(default_factory=list)   # Candidate, with .work_id set when already catalogued
    provider: str | None = None
    providers_failed: bool = False


def _with_details(queryset, work_type):
    return queryset.select_related(DETAILS_RELATED_NAME[work_type], 'artwork')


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
            work_id=None) -> Work:
    work = Work(type=work_type, created_by=user, **common)
    if work_id:
        work.pk = work_id
    work.save(force_insert=True)
    model = DETAILS_MODELS[work_type]
    model.objects.create(work=work, **details)
    if work_type == WorkType.VIDEO:
        return work  # the thumbnail is the platform's link (issue #17): nothing to fetch
    Artwork.objects.create(
        work=work, kind=artwork_kind(work_type),
        provider=artwork_provider, source_url=artwork_url,
    )
    transaction.on_commit(lambda: schedule_artwork(work.pk))
    return work


def create_work(work_type: str, common: dict, details: dict, user, *, artwork_provider=None,
                artwork_url=None, work_id=None) -> tuple[Work, bool]:
    """Create a work, or return the catalogued one with the same identifier.

    Returns (work, created). Two concurrent creations of the same work end on
    the unique indexes of the details tables: the loser gets the winner's row.
    """
    if work_id:
        existing = Work.objects.filter(pk=work_id).first()
        if existing:
            if existing.type != work_type:
                raise WorkConflict(work_id)
            return existing, False
    existing = find_existing(work_type, details)
    if existing:
        return existing, False
    try:
        return _insert(work_type, common, details, user, artwork_provider, artwork_url, work_id), True
    except IntegrityError:
        existing = find_existing(work_type, details)
        if existing is None:
            raise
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


def _urls_to_try(artwork: Artwork, language: str):
    """(provider, url) pairs: the URL found at creation, then each provider of the chain."""
    seen = set()
    if artwork.source_url and artwork.provider:
        seen.add(artwork.source_url)
        yield artwork.provider, artwork.source_url
    for provider in registry.chain(artwork.work.type):
        url = provider.artwork_url(artwork.work, language)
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
    artwork.save()
    return outcome, delay


# ── Publisher and collection of a book (issue #39) ────────────────

BOOK_FILLABLE = ('publisher', 'collection')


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
