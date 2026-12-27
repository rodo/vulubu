"""Who sees and who edits a bibliography (specifications.md § 3.8, issue #61)."""
from django.conf import settings
from django.db import transaction
from django.db.models import Exists, OuterRef, Prefetch, Q
from django.utils import timezone

from catalog.models import DETAILS_RELATED_NAME
from social.models import Block

from .models import Bibliography, BibliographyAuthor, BibliographyItem, BibliographyTag, BibliographyVisibility

WORK_RELATED = ('work__artwork', *(f'work__{name}' for name in DETAILS_RELATED_NAME.values()))


class TooManyBibliographies(Exception):
    """The user is already an author of BIBLIOGRAPHIES_PER_USER_LIMIT bibliographies."""


def visible_bibliographies(viewer):
    """Mine (I am an author), and public ones with an active author and no block, in either direction,
    between me and any of their authors (SOC-8)."""
    mine = Exists(BibliographyAuthor.objects.filter(bibliography=OuterRef('pk'), user=viewer))
    active_author = Exists(BibliographyAuthor.objects.filter(bibliography=OuterRef('pk'), user__is_active=True))
    blocked = Exists(BibliographyAuthor.objects.filter(bibliography=OuterRef('pk')).filter(
        Exists(Block.objects.filter(Q(blocker=viewer, blocked=OuterRef('user_id'))
                                    | Q(blocker=OuterRef('user_id'), blocked=viewer)))))
    return Bibliography.objects.filter(mine | (Q(visibility=BibliographyVisibility.PUBLIC) & active_author & ~blocked))


def with_details(queryset, types):
    """Authors with their profile, tags, and the items of the types the app knows, with their works."""
    items = (BibliographyItem.objects.filter(work__type__in=types)
             .select_related(*WORK_RELATED).order_by('position'))
    authors = (BibliographyAuthor.objects.filter(user__is_active=True)
               .select_related('user__profile').order_by('added_at'))
    return queryset.prefetch_related(
        Prefetch('items', queryset=items, to_attr='known_items'),
        Prefetch('bibliographyauthor_set', queryset=authors, to_attr='active_authors'),
        'tags',
    )


def mine(user):
    return Bibliography.objects.filter(bibliographyauthor__user=user)


def is_author(user, bibliography) -> bool:
    return BibliographyAuthor.objects.filter(bibliography=bibliography, user=user).exists()


def can_delete(user, bibliography) -> bool:
    """Its creator; once the creator is gone, any remaining author."""
    if bibliography.created_by_id is not None:
        return bibliography.created_by_id == user.pk
    return is_author(user, bibliography)


def create(user, data: dict) -> Bibliography:
    with transaction.atomic():
        # Serialises the creations of one user, so two requests cannot both pass the limit.
        type(user).objects.select_for_update().filter(pk=user.pk).first()
        if mine(user).count() >= settings.BIBLIOGRAPHIES_PER_USER_LIMIT:
            raise TooManyBibliographies()
        tags = data.pop('tags', [])
        bibliography = Bibliography.objects.create(created_by=user, **data)
        BibliographyAuthor.objects.create(bibliography=bibliography, user=user)
        set_tags(bibliography, tags)
    return bibliography


def update(bibliography, data: dict) -> Bibliography:
    with transaction.atomic():
        tags = data.pop('tags', None)
        for name, value in data.items():
            setattr(bibliography, name, value)
        bibliography.updated_at = timezone.now()
        bibliography.save()
        if tags is not None:
            set_tags(bibliography, tags)
    return bibliography


def set_tags(bibliography, labels: list[str]) -> None:
    """The bibliography gets exactly these labels; an existing tag keeps its row (and its case)."""
    existing = {tag.label.lower(): tag for tag in BibliographyTag.objects.filter(bibliography=bibliography)}
    wanted = {label.lower(): label for label in labels}
    BibliographyTag.objects.filter(pk__in=[t.pk for key, t in existing.items() if key not in wanted]).delete()
    for key, tag in existing.items():
        if key in wanted and tag.label != wanted[key]:
            tag.label = wanted[key]
            tag.save(update_fields=['label'])
    BibliographyTag.objects.bulk_create(
        BibliographyTag(bibliography=bibliography, label=label) for key, label in wanted.items() if key not in existing)
