from django.db import IntegrityError, transaction
from django.db.models import Count, Q

from accounts.models import Profile
from catalog.models import WorkType

from .models import Follow
from .visibility import visible_entries

ENTRY_RELATED = ('work__artwork', 'work__book_details', 'work__film_details', 'work__series_details',
                 'user__profile')


class CannotFollowSelf(Exception):
    pass


def active_profile(pseudo: str) -> Profile | None:
    return (Profile.objects.select_related('user')
            .filter(pseudo__iexact=pseudo, user__is_active=True).first())


def follow(viewer, target) -> bool:
    """Idempotent; returns True when the subscription is new."""
    if viewer.pk == target.pk:
        raise CannotFollowSelf()
    try:
        with transaction.atomic():
            Follow.objects.create(follower=viewer, followed=target)
        return True
    except IntegrityError:
        return False  # already followed


def unfollow(viewer, target) -> None:
    Follow.objects.filter(follower=viewer, followed=target).delete()


def following_ids(viewer, among=None) -> set[int]:
    qs = Follow.objects.filter(follower=viewer)
    if among is not None:
        qs = qs.filter(followed_id__in=among)
    return set(qs.values_list('followed_id', flat=True))


def feed(viewer, work_type=None):
    """SOC-2: what the people I follow shared, newest first."""
    qs = (visible_entries(viewer)
          .filter(user__followers__follower=viewer)
          .exclude(user=viewer))
    if work_type:
        qs = qs.filter(work_type=work_type)
    return qs.select_related(*ENTRY_RELATED)


def user_entries(viewer, author, work_type=None):
    qs = visible_entries(viewer).filter(user=author)
    if work_type:
        qs = qs.filter(work_type=work_type)
    return qs.select_related(*ENTRY_RELATED)


def work_entries(viewer, work):
    """SOC-3: the reviews of a work that I may read."""
    return visible_entries(viewer).filter(work=work).select_related(*ENTRY_RELATED)


def profile_figures(viewer, profile) -> dict:
    counts = visible_entries(viewer).filter(user=profile.user).aggregate(
        **{t: Count('id', filter=Q(work_type=t)) for t in WorkType.values}
    )
    return {
        'followers_count': Follow.objects.filter(followed=profile.user).count(),
        'following_count': Follow.objects.filter(follower=profile.user).count(),
        'entry_counts': counts,
    }


def search(viewer, query: str, limit: int = 20):
    return (Profile.objects.select_related('user')
            .filter(pseudo__istartswith=query, user__is_active=True)
            .exclude(user=viewer).order_by('pseudo')[:limit])
