"""What the calling app understands (issue #17).

Apps up to 0.7.x throw on a work type they do not know. The app lists the
types it knows in the `X-Vulubu-Types` header (`book,film,series,video`); a
request without it comes from an older app and only gets the types those
apps know. Everything that shows works or entries filters with `known_types`.
"""
from catalog.models import WorkType

TYPES_HEADER = 'X-Vulubu-Types'
# The types every app version knows.
LEGACY_TYPES = (WorkType.BOOK, WorkType.FILM, WorkType.SERIES)


def known_types(request) -> list[str]:
    header = request.headers.get(TYPES_HEADER)
    if header is None:
        return list(LEGACY_TYPES)
    sent = {value.strip() for value in header.split(',')}
    # The legacy types are always understood, even if a client forgets one.
    return [t for t in WorkType.values if t in sent or t in LEGACY_TYPES]


def knows(request, work_type: str) -> bool:
    return work_type in known_types(request)


def shown_types(request) -> list[str]:
    """What the caller's own lists show (issue #146): the types the app knows, among the kinds of
    works the user chose (every type until they choose). When the app knows none of them (only
    shows, chosen on Android, read from the web app), every type it knows, as the app itself does."""
    types = known_types(request)
    chosen = getattr(getattr(request.user, 'profile', None), 'work_types', None)
    shown = [t for t in types if t in (chosen or types)]
    return shown or types
