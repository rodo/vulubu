"""Entry writes and the sync feed (specifications.md § 6.3)."""
from datetime import timedelta

from django.db import transaction
from django.db.models import Q
from django.db.models.functions import Now, Lower

from accounts.services import ensure_profile
from social import services as social_services

from .models import Entry, EntryTag, Tag

# Rows written by concurrent transactions may commit out of `updated_at`
# order: the first page of a sync looks this far back (docs/data-model.md § 6.1).
SYNC_OVERLAP = timedelta(minutes=1)
SYNC_PAGE_SIZE = 200
WRITE_FIELDS = [
    'finished_on', 'status', 'rating_objective', 'rating_personal', 'review', 'shared_note', 'quote', 'visibility',
    'book_format', 'medium', 'language_version', 'seasons_watched', 'top_rank',
]


class NotYours(Exception):
    """The id belongs to another user's entry."""


def _set_tags(user, entry, labels):
    tags = []
    for label in labels:
        tag = Tag.objects.filter(user=user).annotate(l=Lower('label')).filter(l=label.lower()).first()
        if tag is None:
            tag = Tag.objects.create(user=user, label=label)
        tags.append(tag)
    EntryTag.objects.filter(entry=entry).exclude(tag__in=tags).delete()
    existing = set(EntryTag.objects.filter(entry=entry).values_list('tag_id', flat=True))
    EntryTag.objects.bulk_create([EntryTag(entry=entry, tag=tag) for tag in tags if tag.pk not in existing])


@transaction.atomic
def put_entry(user, entry_id, data) -> tuple[Entry, bool]:
    """Create or replace an entry (idempotent PUT). The last write wins."""
    entry = Entry.objects.select_for_update().filter(pk=entry_id).first()
    if entry is not None and entry.user_id != user.pk:
        raise NotYours(entry_id)
    created = entry is None
    if created:
        entry = Entry(pk=entry_id, user=user, created_at=Now())
    if 'visibility' not in data:
        data['visibility'] = entry.visibility if not created else ensure_profile(user).default_visibility
    entry.work = data['work']
    entry.work_type = data['work'].type
    for name in WRITE_FIELDS:
        default = '' if name in ('review', 'shared_note', 'quote') else None
        setattr(entry, name, data.get(name, default))
    if not entry.seasons_watched:
        entry.seasons_watched = None
    entry.updated_at = Now()
    entry.deleted_at = None
    entry.save(force_insert=created)
    _set_tags(user, entry, data.get('tags', []))
    social_services.accept_for_entry(user, entry.work)
    entry.refresh_from_db()
    return entry, created


@transaction.atomic
def delete_entry(user, entry_id) -> bool:
    """Soft delete, so that the deletion reaches the other devices. False if unknown."""
    entry = Entry.objects.select_for_update().filter(pk=entry_id, user=user).first()
    if entry is None:
        return False
    if entry.deleted_at is None:
        entry.deleted_at = Now()
        entry.updated_at = Now()
        entry.save(update_fields=['deleted_at', 'updated_at'])
    return True


def sync_page(user, since=None, after=None, limit=SYNC_PAGE_SIZE, types=None):
    """My entries changed since `since`, deletions included, ordered by (updated_at, id).

    `after` is the (updated_at, id) of the last row of the previous page.
    """
    entries = Entry.objects.filter(user=user)
    if types is not None:
        # Issue #17: an older app does not receive the types it does not know.
        entries = entries.filter(work_type__in=types)
    if after is not None:
        updated_at, entry_id = after
        entries = entries.filter(Q(updated_at__gt=updated_at) | Q(updated_at=updated_at, id__gt=entry_id))
    elif since is not None:
        entries = entries.filter(updated_at__gt=since - SYNC_OVERLAP)
    rows = list(
        entries.order_by('updated_at', 'id')
        .select_related('work__artwork', 'work__book_details', 'work__film_details', 'work__series_details',
                        'work__video_details')
        .prefetch_related('tags')[:limit + 1]
    )
    return rows[:limit], len(rows) > limit
