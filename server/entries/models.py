"""Entries: a work to read or watch, in progress or finished, with two optional ratings (docs/data-model.md § 6).

The composite foreign key `(work_id, work_type) → catalog_work (id, type)`
and the checks on the `seasons_watched` array are added by `RunSQL` in the
migrations: Django cannot declare them. So is the composite foreign key
`(performance_id, work_id) → catalog_show_performance (id, work_id)` with
`ON DELETE SET NULL (performance_id)` (§ 6.1): a show entry can only cite a
performance of its own show, and losing it keeps the entry.
"""
from django.conf import settings
from django.contrib.postgres.fields import ArrayField
from django.db import models
from django.db.models import F, OuterRef, Q, Subquery
from django.db.models.functions import Lower, Now
from django.utils.translation import gettext_lazy as _

import vulubu.db  # noqa: F401  (registers the `length` lookup)
from accounts.models import Visibility
from catalog.models import Performance, Work, WorkType


class Status(models.TextChoices):
    PLANNED = 'planned', _('to read or watch')
    FINISHED = 'finished', _('finished')
    ABANDONED = 'abandoned', _('abandoned')
    IN_PROGRESS = 'in_progress', _('in progress')


class BookFormat(models.TextChoices):
    PAPER = 'paper', _('paper')
    EBOOK = 'ebook', _('e-book')
    AUDIO = 'audio', _('audio')


class Medium(models.TextChoices):
    CINEMA = 'cinema', _('cinema')
    TV = 'tv', _('television')
    STREAMING = 'streaming', _('streaming')
    PHYSICAL = 'physical', _('DVD or Blu-ray')


class StreamingPlatform(models.TextChoices):
    """Issue #139: where a film or a series was watched. Brand names are not translated.

    Adding a platform is one line here, in `StreamingPlatform` of the Android `:core` module
    and in the web app (`web/src/viewings/platforms.ts`), plus a migration of
    `entries_viewing_platform_valid`.
    """

    NETFLIX = 'netflix', 'Netflix'
    PRIME_VIDEO = 'prime_video', 'Prime Video'
    DISNEY_PLUS = 'disney_plus', 'Disney+'
    APPLE_TV = 'apple_tv', 'Apple TV+'
    CANAL_PLUS = 'canal_plus', 'Canal+'
    MAX = 'max', 'Max'
    PARAMOUNT_PLUS = 'paramount_plus', 'Paramount+'
    ARTE = 'arte', 'arte.tv'
    FRANCE_TV = 'france_tv', 'france.tv'
    MUBI = 'mubi', 'MUBI'
    OTHER = 'other', _('other')


# Issue #139: the work types a viewing exists for.
VIEWING_TYPES = [WorkType.FILM, WorkType.SERIES]


class LanguageVersion(models.TextChoices):
    VO = 'vo', _('original version')
    VF = 'vf', _('dubbed')
    VOST = 'vost', _('subtitled')


# Type-specific fields and the work types allowed to fill them.
TYPE_FIELDS = {
    'book_format': {WorkType.BOOK},
    'medium': {WorkType.FILM, WorkType.SERIES},
    'language_version': {WorkType.FILM, WorkType.SERIES},
    'seasons_watched': {WorkType.SERIES},
    'performance': {WorkType.SHOW},
}


class Tag(models.Model):
    """Free labels, private to each user (docs/data-model.md § 6.2)."""

    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name='+', db_index=False)
    label = models.TextField()
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())

    class Meta:
        verbose_name = _('tag')
        constraints = [
            models.UniqueConstraint(F('user'), Lower('label'), name='entries_tag_user_label_uniq'),
            models.CheckConstraint(condition=Q(label__length__gte=1, label__length__lte=50),
                                   name='entries_tag_label_length'),
        ]

    def __str__(self):
        return self.label


class Entry(models.Model):
    id = models.UUIDField(primary_key=True)  # always chosen by the app (UUID v7)
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name='entries',
                             db_index=False)
    work = models.ForeignKey(Work, on_delete=models.RESTRICT, related_name='entries', db_index=False)
    work_type = models.TextField(choices=WorkType.choices)
    finished_on = models.DateField(_('finished on'), null=True, blank=True)  # NULL = no end date
    status = models.TextField(choices=Status.choices, default=Status.PLANNED, db_default=Status.PLANNED)
    # NULL = not rated, which is not 0 (specifications.md § 3.5).
    rating_objective = models.SmallIntegerField(_('objective rating'), null=True, blank=True)
    rating_personal = models.SmallIntegerField(_('personal rating'), null=True, blank=True)
    # The review is for its author only; the shared note is what others see
    # of a shared entry (specifications.md § 3.5, decision 20).
    review = models.TextField(_('review'), blank=True, default='', db_default='')
    shared_note = models.TextField(_('shared note'), blank=True, default='', db_default='')
    quote = models.TextField(_('quote'), blank=True, default='', db_default='')
    visibility = models.TextField(choices=Visibility.choices, default=Visibility.PRIVATE,
                                  db_default=Visibility.PRIVATE)
    book_format = models.TextField(choices=BookFormat.choices, null=True, blank=True)
    medium = models.TextField(choices=Medium.choices, null=True, blank=True)
    language_version = models.TextField(choices=LanguageVersion.choices, null=True, blank=True)
    seasons_watched = ArrayField(models.SmallIntegerField(), null=True, blank=True)
    # CLA-3: the user's order between works of equal rating in their top (drag and drop), smallest first.
    top_rank = models.IntegerField(_('rank in my top'), null=True, blank=True)
    # Decision 33: the performance of the show I went to (or plan to). The database
    # constraint is the composite key of the migration, not this field's.
    performance = models.ForeignKey(Performance, null=True, blank=True, on_delete=models.DO_NOTHING,
                                    db_constraint=False, db_index=False, related_name='entries')
    tags = models.ManyToManyField(Tag, through='EntryTag', related_name='entries', blank=True)
    created_at = models.DateTimeField(db_default=Now())
    updated_at = models.DateTimeField(db_default=Now())
    deleted_at = models.DateTimeField(null=True, blank=True)

    class Meta:
        verbose_name = _('entry')
        verbose_name_plural = _('entries')
        constraints = [
            models.CheckConstraint(condition=Q(work_type__in=WorkType.values), name='entries_work_type_valid'),
            models.CheckConstraint(condition=Q(status__in=Status.values), name='entries_status_valid'),
            models.CheckConstraint(condition=Q(rating_objective__gte=0, rating_objective__lte=5),
                                   name='entries_rating_objective_range'),
            models.CheckConstraint(condition=Q(rating_personal__gte=0, rating_personal__lte=5),
                                   name='entries_rating_personal_range'),
            models.CheckConstraint(condition=Q(review__length__lte=5000), name='entries_review_length'),
            models.CheckConstraint(condition=Q(shared_note__length__lte=5000), name='entries_shared_note_length'),
            models.CheckConstraint(condition=Q(quote__length__lte=500), name='entries_quote_length'),
            models.CheckConstraint(condition=Q(visibility__in=Visibility.values), name='entries_visibility_valid'),
            models.CheckConstraint(condition=Q(book_format__in=BookFormat.values), name='entries_book_format_valid'),
            models.CheckConstraint(condition=Q(medium__in=Medium.values), name='entries_medium_valid'),
            models.CheckConstraint(condition=Q(language_version__in=LanguageVersion.values),
                                   name='entries_language_version_valid'),
            # A type-specific field only exists for its type.
            models.CheckConstraint(condition=Q(book_format__isnull=True) | Q(work_type=WorkType.BOOK),
                                   name='entries_book_format_type'),
            models.CheckConstraint(condition=Q(medium__isnull=True) | Q(work_type__in=[WorkType.FILM, WorkType.SERIES]),
                                   name='entries_medium_type'),
            models.CheckConstraint(condition=Q(medium__isnull=True) | ~Q(medium=Medium.CINEMA) | Q(work_type=WorkType.FILM),
                                   name='entries_medium_cinema'),
            models.CheckConstraint(
                condition=Q(language_version__isnull=True) | Q(work_type__in=[WorkType.FILM, WorkType.SERIES]),
                name='entries_version_type'),
            models.CheckConstraint(condition=Q(seasons_watched__isnull=True) | Q(work_type=WorkType.SERIES),
                                   name='entries_seasons_type'),
            models.CheckConstraint(condition=Q(seasons_watched__isnull=True) | Q(seasons_watched__len__lte=100),
                                   name='entries_seasons_max'),
            models.CheckConstraint(condition=Q(top_rank__isnull=True) | Q(top_rank__gte=0), name='entries_top_rank_min'),
            models.CheckConstraint(condition=Q(performance__isnull=True) | Q(work_type=WorkType.SHOW),
                                   name='entries_performance_type'),
            # A work to read or watch has no end date yet.
            models.CheckConstraint(condition=~Q(status=Status.PLANNED) | Q(finished_on__isnull=True),
                                   name='entries_planned_no_date'),
        ]
        indexes = [
            models.Index(fields=['user', 'updated_at', 'id'], name='entries_sync_idx'),
            models.Index(fields=['user', 'work_type', '-finished_on', '-created_at'], name='entries_mine_idx',
                         condition=Q(deleted_at__isnull=True)),
            models.Index(fields=['work', 'visibility'], name='entries_work_idx', condition=Q(deleted_at__isnull=True)),
            models.Index(fields=['user', '-created_at'], name='entries_shared_idx',
                         condition=Q(deleted_at__isnull=True) & ~Q(visibility=Visibility.PRIVATE)),
            models.Index(fields=['work_type', 'finished_on', 'work'], name='entries_rankings_idx',
                         include=['rating_objective', 'rating_personal'],
                         condition=Q(deleted_at__isnull=True) & ~Q(visibility=Visibility.PRIVATE)
                         & Q(status=Status.FINISHED, finished_on__isnull=False)),
            models.Index(fields=['deleted_at'], name='entries_deleted_idx', condition=Q(deleted_at__isnull=False)),
            models.Index(fields=['performance'], name='entries_performance_idx', condition=Q(performance__isnull=False)),
        ]

    def __str__(self):
        return f'{self.work_id} by {self.user_id} ({self.status})'


class EntryTag(models.Model):
    """Link table: one row per (entry, tag), primary key on both columns."""

    pk = models.CompositePrimaryKey('entry_id', 'tag_id')
    entry = models.ForeignKey(Entry, on_delete=models.CASCADE, db_index=False)
    tag = models.ForeignKey(Tag, on_delete=models.CASCADE, db_index=False)

    class Meta:
        db_table = 'entries_entry_tags'
        indexes = [models.Index(fields=['tag'], name='entries_entry_tags_tag_idx')]


class Loan(models.Model):
    """FIC-8: one of my books lent to a friend, until I get it back (docs/data-model.md § 6.3).

    Returned loans stay: the history of the entry. The lender sees them with their entry, the
    borrower in "Borrowed books" (issue #170).
    """

    id = models.UUIDField(primary_key=True)  # chosen by the app (UUID v7), to lend offline
    # NULL: the lender deleted their account (`delete_account` detaches the loans first); the
    # borrower still sees the loan, from "a deleted account". A purged entry takes its loans along.
    entry = models.ForeignKey(Entry, on_delete=models.CASCADE, null=True, blank=True, related_name='loans',
                              db_index=False)
    # The entry's work, kept for the borrower once the entry is gone (issue #170).
    work = models.ForeignKey(Work, on_delete=models.RESTRICT, related_name='+', db_index=False)
    # NULL: the borrower deleted their account; the loan stays until I get the book back.
    borrower = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.SET_NULL, null=True, blank=True,
                                 related_name='+', db_index=False, verbose_name=_('borrower'))
    lent_on = models.DateField(_('lent on'))
    returned_on = models.DateField(_('returned on'), null=True, blank=True)  # NULL while lent
    created_at = models.DateTimeField(db_default=Now())
    updated_at = models.DateTimeField(db_default=Now())

    class Meta:
        verbose_name = _('loan')
        verbose_name_plural = _('loans')
        constraints = [
            models.CheckConstraint(condition=Q(returned_on__isnull=True) | Q(returned_on__gte=F('lent_on')),
                                   name='entries_loan_returned_after_lent'),
            # One loan at a time per entry.
            models.UniqueConstraint(fields=['entry'], condition=Q(returned_on__isnull=True),
                                    name='entries_loan_one_open'),
        ]
        indexes = [
            models.Index(fields=['entry'], name='entries_loan_entry_idx'),
            models.Index(fields=['borrower'], name='entries_loan_borrower_idx'),
            models.Index(fields=['work'], name='entries_loan_work_idx'),
        ]

    def __str__(self):
        return f'{self.entry_id} → {self.borrower_id} ({self.lent_on})'


class Viewing(models.Model):
    """Issue #139: I watched a film or a series on a streaming platform (docs/data-model.md § 6.4).

    Apart from the entries: a viewing needs no entry, and the same work may have several; the
    latest counts. Those who see it follow my default visibility, read at each request (no
    column). The composite foreign key `(work_id, work_type) → catalog_work (id, type)` is added
    by `RunSQL` in the migration.
    """

    id = models.UUIDField(primary_key=True)  # chosen by the app (UUID v7), to add one offline
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name='viewings',
                             db_index=False)
    work = models.ForeignKey(Work, on_delete=models.RESTRICT, related_name='viewings', db_index=False)
    work_type = models.TextField(choices=WorkType.choices)
    platform = models.TextField(_('platform'), choices=StreamingPlatform.choices)
    created_at = models.DateTimeField(db_default=Now())

    class Meta:
        verbose_name = _('viewing')
        verbose_name_plural = _('viewings')
        constraints = [
            models.CheckConstraint(condition=Q(work_type__in=VIEWING_TYPES), name='entries_viewing_type'),
            models.CheckConstraint(condition=Q(platform__in=StreamingPlatform.values),
                                   name='entries_viewing_platform_valid'),
        ]
        indexes = [
            # The latest viewing of each user for a work (the work page).
            models.Index(fields=['work', 'user', '-created_at'], name='entries_viewing_work_idx'),
            models.Index(fields=['user', 'created_at'], name='entries_viewing_user_idx'),
        ]

    def __str__(self):
        return f'{self.work_id} by {self.user_id} on {self.platform}'


def latest_viewing(viewings):
    """Issue #139: the platform of the entry author's latest viewing of its work, among `viewings`
    (a subquery to annotate entries with: no request per entry)."""
    return Subquery(viewings.filter(user=OuterRef('user_id'), work=OuterRef('work_id'))
                    .order_by('-created_at', '-id').values('platform')[:1])
