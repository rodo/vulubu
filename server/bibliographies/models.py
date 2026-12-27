"""Bibliographies: ordered, commented lists of works, co-edited by their authors (docs/data-model.md § 12).

The private note and the tags belong to the bibliography: its authors see
them, its readers never do (specifications.md § 3.8).
"""
from django.conf import settings
from django.db import models
from django.db.models import F, Q
from django.db.models.functions import Lower, Now
from django.utils.translation import gettext_lazy as _

import vulubu.db  # noqa: F401  (registers the `length` lookup)
from catalog.models import Work


class BibliographyVisibility(models.TextChoices):
    """Two levels only, unlike entries: no `followers` (decision 32)."""

    PRIVATE = 'private', _('private')
    PUBLIC = 'public', _('public')


class Bibliography(models.Model):
    TITLE_MAX = 200
    NOTE_MAX = 5000
    # BIB-3: positions run from 0 to MAX_ITEMS - 1, so the check on `position` caps the size.
    MAX_ITEMS = 50

    title = models.TextField(_('title'))
    public_note = models.TextField(_('public note'), blank=True, default='', db_default='')
    private_note = models.TextField(_('private note'), blank=True, default='', db_default='')
    visibility = models.TextField(_('visibility'), choices=BibliographyVisibility.choices,
                                  default=BibliographyVisibility.PRIVATE, db_default=BibliographyVisibility.PRIVATE)
    # Kept when the creator deletes their account, as long as another author remains.
    created_by = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.SET_NULL, null=True, blank=True,
                                   related_name='+', db_index=False)
    authors = models.ManyToManyField(settings.AUTH_USER_MODEL, through='BibliographyAuthor',
                                     related_name='bibliographies')
    works = models.ManyToManyField(Work, through='BibliographyItem', related_name='bibliographies')
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())
    updated_at = models.DateTimeField(db_default=Now())

    class Meta:
        verbose_name = _('bibliography')
        verbose_name_plural = _('bibliographies')
        constraints = [
            models.CheckConstraint(condition=Q(title__length__gte=1, title__length__lte=200),
                                   name='bibliographies_title_length'),
            models.CheckConstraint(condition=Q(public_note__length__lte=5000),
                                   name='bibliographies_public_note_length'),
            models.CheckConstraint(condition=Q(private_note__length__lte=5000),
                                   name='bibliographies_private_note_length'),
            models.CheckConstraint(condition=Q(visibility__in=BibliographyVisibility.values),
                                   name='bibliographies_visibility_valid'),
        ]
        indexes = [
            # Public bibliographies of a user and of everyone, most recently updated first.
            models.Index(fields=['-updated_at'], name='biblio_public_idx',
                         condition=Q(visibility=BibliographyVisibility.PUBLIC)),
            models.Index(fields=['created_by'], name='biblio_created_by_idx'),
        ]

    def __str__(self):
        return self.title


class BibliographyAuthor(models.Model):
    """The users who co-edit a bibliography; the creator is the first one."""

    pk = models.CompositePrimaryKey('bibliography_id', 'user_id')
    bibliography = models.ForeignKey(Bibliography, on_delete=models.CASCADE, db_index=False)
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name='+', db_index=False)
    added_at = models.DateTimeField(auto_now_add=True, db_default=Now())

    class Meta:
        db_table = 'bibliographies_author'
        verbose_name = _('bibliography author')
        # "My bibliographies"; the primary key covers the other direction.
        indexes = [models.Index(fields=['user'], name='biblio_author_user_idx')]

    def __str__(self):
        return f'{self.user_id} in {self.bibliography_id}'


class BibliographyItem(models.Model):
    """A work in a bibliography, at a position chosen by the authors, with an optional comment."""

    COMMENT_MAX = 1000

    pk = models.CompositePrimaryKey('bibliography_id', 'work_id')
    bibliography = models.ForeignKey(Bibliography, on_delete=models.CASCADE, related_name='items', db_index=False)
    work = models.ForeignKey(Work, on_delete=models.CASCADE, related_name='+', db_index=False)
    position = models.SmallIntegerField(_('position'))
    comment = models.TextField(_('comment'), blank=True, default='', db_default='')
    added_by = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.SET_NULL, null=True, blank=True,
                                 related_name='+', db_index=False)
    added_at = models.DateTimeField(auto_now_add=True, db_default=Now())

    class Meta:
        db_table = 'bibliographies_item'
        verbose_name = _('bibliography item')
        ordering = ['position']
        constraints = [
            models.CheckConstraint(condition=Q(position__gte=0, position__lt=Bibliography.MAX_ITEMS),
                                   name='bibliographies_item_position_range'),
            models.CheckConstraint(condition=Q(comment__length__lte=1000), name='bibliographies_item_comment_length'),
            # Deferred, so that a reorder can swap positions inside one transaction.
            models.UniqueConstraint(fields=['bibliography', 'position'], name='bibliographies_item_position_uniq',
                                    deferrable=models.Deferrable.DEFERRED),
        ]
        indexes = [
            models.Index(fields=['work'], name='biblio_item_work_idx'),
            models.Index(fields=['added_by'], name='biblio_item_added_by_idx'),
        ]

    def __str__(self):
        return f'{self.work_id} at {self.position} in {self.bibliography_id}'


class BibliographyTag(models.Model):
    """Labels of a bibliography, separate from the entry tags and shared by its authors."""

    bibliography = models.ForeignKey(Bibliography, on_delete=models.CASCADE, related_name='tags', db_index=False)
    label = models.TextField(_('label'))
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())

    class Meta:
        db_table = 'bibliographies_tag'
        verbose_name = _('bibliography tag')
        constraints = [
            # Also the index on bibliography_id.
            models.UniqueConstraint(F('bibliography'), Lower('label'), name='bibliographies_tag_label_uniq'),
            models.CheckConstraint(condition=Q(label__length__gte=1, label__length__lte=50),
                                   name='bibliographies_tag_label_length'),
        ]

    def __str__(self):
        return self.label
