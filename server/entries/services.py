"""Entry writes and the sync feed (specifications.md § 6.3)."""
from datetime import timedelta

from django.db import transaction
from django.db.models import F, OuterRef, Prefetch, Q, Subquery
from django.db.models.functions import Now, Lower
from django.utils.translation import gettext as _
from rest_framework.exceptions import ValidationError

from accounts.models import User
from accounts.services import ensure_profile
from catalog.models import work_prefetch, work_related
from social import services as social_services
from social.models import Friendship

from .models import Entry, EntryTag, Loan, Tag, Viewing, latest_viewing

# Rows written by concurrent transactions may commit out of `updated_at`
# order: the first page of a sync looks this far back (docs/data-model.md § 6.1).
SYNC_OVERLAP = timedelta(minutes=1)
SYNC_PAGE_SIZE = 200
WRITE_FIELDS = [
    'finished_on', 'status', 'rating_objective', 'rating_personal', 'review', 'shared_note', 'quote', 'visibility',
    'book_format', 'medium', 'language_version', 'seasons_watched', 'top_rank', 'performance',
]


class NotYours(Exception):
    """The id belongs to another user's entry."""


def loan_prefetch():
    """The loans of the entries, with their borrower's profile (FIC-8)."""
    return Prefetch('loans', queryset=Loan.objects.select_related('borrower__profile'))


def borrowed_loans(user):
    """Issue #170: the books lent to me, the current ones first, then the returned ones, latest first.

    A loan of an entry its lender deleted is gone; one whose lender deleted their account stays,
    without its entry (`delete_account`).
    """
    mine = Entry.objects.filter(user=user, work=OuterRef('work_id'), deleted_at__isnull=True)
    return (Loan.objects.filter(borrower=user)
            .filter(Q(entry__isnull=True) | Q(entry__deleted_at__isnull=True))
            .select_related('entry__user__profile', *work_related('work__'))
            .prefetch_related(work_prefetch('work__'))
            .annotate(my_entry_id=Subquery(mine.order_by('created_at').values('pk')[:1]))
            .order_by(F('returned_on').desc(nulls_first=True), '-lent_on', '-created_at'))


def _loan_refused(message, code):
    raise ValidationError({'loans': [message]}, code=code)


def _set_loans(user, entry, loans):
    """FIC-8: the loans sent with the entry, created or returned by their id.

    The borrower and the loan date never change; a return date, once set, stays. A new loan
    while another is open closes the older one that day: the book came back in between (two
    devices that lent it without seeing each other's loan).
    """
    # Returns first: a loan may be given back and the book lent again in the same write.
    for data in sorted(loans, key=lambda loan: loan['returned_on'] is None):
        loan = Loan.objects.select_for_update().filter(pk=data['id']).first()
        if loan is not None:
            if loan.entry_id != entry.pk:
                _loan_refused(_('This loan belongs to another entry.'), 'loan_conflict')
            if loan.returned_on is None and data['returned_on'] is not None:
                loan.returned_on = max(data['returned_on'], loan.lent_on)
                loan.updated_at = Now()
                loan.save(update_fields=['returned_on', 'updated_at'])
            continue
        pseudo = (data['borrower'] or '').strip()
        borrower = User.objects.filter(profile__pseudo__iexact=pseudo).first() if pseudo else None
        # A loan already over when it arrives (lent and back offline) is history: the friendship
        # may have ended since, and refusing it would block the entry for good on the phone.
        if (borrower is None or borrower.pk == user.pk
                or (data['returned_on'] is None
                    and not Friendship.objects.filter(**Friendship.pair(user, borrower)).exists())):
            _loan_refused(_('A book is only lent to a friend.'), 'not_a_friend')
        open_loan = Loan.objects.select_for_update().filter(entry=entry, returned_on__isnull=True).first()
        if open_loan is not None and data['returned_on'] is None:
            open_loan.returned_on = max(data['lent_on'], open_loan.lent_on)
            open_loan.updated_at = Now()
            open_loan.save(update_fields=['returned_on', 'updated_at'])
        Loan.objects.create(id=data['id'], entry=entry, work_id=entry.work_id, borrower=borrower,
                            lent_on=data['lent_on'], returned_on=data['returned_on'])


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
    if 'loans' in data:
        _set_loans(user, entry, data['loans'])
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


def _touch_entries(user, work_id):
    """My entries of the work carry its latest viewing: the next sync brings them again."""
    Entry.objects.filter(user=user, work_id=work_id, deleted_at__isnull=True).update(updated_at=Now())


def put_viewing(user, viewing_id, data) -> tuple[Viewing, bool]:
    """Issue #139: create or replace one of my viewings, idempotent on its id (sent again after a
    lost answer). Someone else's id is `NotYours`."""
    with transaction.atomic():
        viewing = Viewing.objects.select_for_update().filter(pk=viewing_id).first()
        if viewing is not None and viewing.user_id != user.pk:
            raise NotYours()
        created = viewing is None
        if created:
            viewing = Viewing(id=viewing_id, user=user)
        viewing.work = data['work']
        viewing.work_type = data['work'].type
        viewing.platform = data['platform']
        previous_work = None if created else viewing.work_id
        viewing.save(force_insert=created)
        viewing.refresh_from_db(fields=['created_at'])
        _touch_entries(user, viewing.work_id)
        if previous_work and previous_work != viewing.work_id:
            _touch_entries(user, previous_work)
    return viewing, created


def delete_viewing(user, viewing_id) -> bool:
    """Issue #139: a viewing is deleted for good (nothing syncs it back). False if unknown."""
    with transaction.atomic():
        viewing = Viewing.objects.select_for_update().filter(pk=viewing_id, user=user).first()
        if viewing is None:
            return False
        viewing.delete()
        _touch_entries(user, viewing.work_id)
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
        .select_related(*work_related('work__'))
        .prefetch_related('tags', loan_prefetch(), work_prefetch('work__'))
        .annotate(latest_viewing=latest_viewing(Viewing.objects))[:limit + 1]
    )
    return rows[:limit], len(rows) > limit
