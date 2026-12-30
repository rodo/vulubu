"""Issue #126: what the public page of a share link shows (`/s/<token>/`)."""
from django.conf import settings

from catalog.models import WorkType
from catalog.serializers import ArtworkField
from vulubu.images import site_url

# OEU-9: the same independent bookshops as android/core/…/Bookshops.kt and web/src/entries/bookshops.ts.
BOOKSHOPS = [
    ('Librairies indépendantes', 'https://www.librairiesindependantes.com/product/{isbn13}/'),
    ('Place des Libraires', 'https://www.placedeslibraires.fr/livre/{isbn13}'),
]

STARS = 5


def isbn13_of(isbn13: str | None, isbn10: str | None) -> str | None:
    """The ISBN-13 of a book, converted from its ISBN-10 when it has only that one."""
    if isbn13:
        return isbn13
    if not isbn10 or len(isbn10) != 10:
        return None
    core = '978' + isbn10[:9]
    total = sum(int(d) * (1 if i % 2 == 0 else 3) for i, d in enumerate(core))
    return core + str((10 - total % 10) % 10)


def bookshop_links(details) -> list[dict]:
    isbn = isbn13_of(getattr(details, 'isbn13', None), getattr(details, 'isbn10', None))
    if not isbn:
        return []
    return [{'name': name, 'url': url.replace('{isbn13}', isbn)} for name, url in BOOKSHOPS]


def creators_of(work) -> list[str]:
    """The people named next to the title: authors, directors, creators of a series."""
    details = work.details
    field = {WorkType.BOOK: 'authors', WorkType.FILM: 'directors', WorkType.SERIES: 'creators',
             WorkType.SHOW: 'directors'}.get(work.type)
    return list(getattr(details, field, None) or []) if field and details else []


# Smallest og:image that Facebook shows (X's "summary" card needs 144 × 144).
PREVIEW_MIN_SIDE = 200


def preview_image(artwork: dict) -> dict | None:
    """Issue #127: the image of the page's preview in messaging apps and networks (og:image).

    The light thumbnail (ARTWORK_THUMBNAIL_WIDTH wide, never enlarged) when both its sides reach
    PREVIEW_MIN_SIDE, so a portrait cover; otherwise (a landscape poster gives about 200 × 133)
    the full image. Its size is given when known (not for a video's platform image).
    """
    if artwork.get('status') != 'ok' or not artwork.get('url'):
        return None
    width, height = artwork.get('width'), artwork.get('height')
    if not width or not height:
        return {'url': artwork['url'], 'width': None, 'height': None}
    thumb_width = min(width, settings.ARTWORK_THUMBNAIL_WIDTH)
    thumb_height = round(height * thumb_width / width)
    if artwork.get('thumbnail_url') and min(thumb_width, thumb_height) >= PREVIEW_MIN_SIDE:
        return {'url': artwork['thumbnail_url'], 'width': thumb_width, 'height': thumb_height}
    return {'url': artwork['url'], 'width': width, 'height': height}


def footer_context() -> dict:
    return {'android_url': site_url('/android'), 'web_url': site_url('/')}


def page_context(link) -> dict:
    work = link.work
    details = work.details
    artwork = ArtworkField().to_representation(work)
    rating = link.rating_personal
    return {
        'link': link,
        'work': work,
        'pseudo': link.sharer.profile.pseudo,
        'creators': ', '.join(creators_of(work)),
        'publisher': getattr(details, 'publisher', None) if work.type == WorkType.BOOK else None,
        'cover_url': artwork.get('url') if artwork.get('status') == 'ok' else None,
        'preview': preview_image(artwork),
        'rating': rating,
        'stars': None if rating is None else '★' * rating + '☆' * (STARS - rating),
        'video_url': getattr(details, 'url', None) if work.type == WorkType.VIDEO else None,
        'bookshops': bookshop_links(details) if work.type == WorkType.BOOK else [],
        'page_url': site_url(f'/s/{link.token}/'),
        **footer_context(),
    }
