from django.db import IntegrityError, transaction
from django.db.models import Count, Q

from accounts.models import Profile
from catalog.models import WorkType

from .models import Block, Follow, Report
from .visibility import blocks_between, visible_entries

ENTRY_RELATED = ('work__artwork', 'work__book_details', 'work__film_details', 'work__series_details',
                 'user__profile')


class CannotFollowSelf(Exception):
    pass


class Blocked(Exception):
    """A block stands between the two accounts."""


class CannotTargetSelf(Exception):
    pass


class NotReportable(Exception):
    """The entry does not exist, or the reporter cannot see it."""


def active_profile(pseudo: str) -> Profile | None:
    return (Profile.objects.select_related('user')
            .filter(pseudo__iexact=pseudo, user__is_active=True).first())


def follow(viewer, target) -> bool:
    """Idempotent; returns True when the subscription is new."""
    if viewer.pk == target.pk:
        raise CannotFollowSelf()
    if blocks_between(viewer, target).exists():
        raise Blocked()
    try:
        with transaction.atomic():
            Follow.objects.create(follower=viewer, followed=target)
        return True
    except IntegrityError:
        return False  # already followed


def unfollow(viewer, target) -> None:
    Follow.objects.filter(follower=viewer, followed=target).delete()


def is_blocked_by(viewer, target) -> bool:
    return Block.objects.filter(blocker=target, blocked=viewer).exists()


def has_blocked(viewer, target) -> bool:
    return Block.objects.filter(blocker=viewer, blocked=target).exists()


def block(viewer, target) -> bool:
    """SOC-8, idempotent: the follows end in both directions, in the same transaction."""
    if viewer.pk == target.pk:
        raise CannotTargetSelf()
    with transaction.atomic():
        _, created = Block.objects.get_or_create(blocker=viewer, blocked=target)
        Follow.objects.filter(Q(follower=viewer, followed=target) | Q(follower=target, followed=viewer)).delete()
    return created


def unblock(viewer, target) -> None:
    Block.objects.filter(blocker=viewer, blocked=target).delete()


def report(viewer, reason: str, comment: str, target_user=None, entry_id=None) -> Report:
    """SOC-8: a user, or an entry the reporter can see (its shared note), for the moderators."""
    if target_user is not None:
        if target_user.pk == viewer.pk:
            raise CannotTargetSelf()
        return Report.objects.create(reporter=viewer, target_user=target_user, reason=reason, comment=comment)
    entry = visible_entries(viewer).filter(pk=entry_id).exclude(user=viewer).first()
    if entry is None:
        raise NotReportable()
    return Report.objects.create(reporter=viewer, target_entry=entry, reason=reason, comment=comment)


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
    """SOC-3: the entries of a work that I may read (others show their shared note)."""
    return visible_entries(viewer).filter(work=work).select_related(*ENTRY_RELATED)


def shared_entry(viewer, entry_id):
    """One entry I may read, as on a list (#34); None when it is hidden from me or does not exist."""
    return visible_entries(viewer).filter(pk=entry_id).select_related(*ENTRY_RELATED).first()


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
    """Nobody I blocked, nor anybody who blocked me."""
    hidden = Block.objects.filter(blocker=viewer).values('blocked')
    hiding = Block.objects.filter(blocked=viewer).values('blocker')
    return (Profile.objects.select_related('user')
            .filter(pseudo__istartswith=query, user__is_active=True)
            .exclude(user=viewer).exclude(user__in=hidden).exclude(user__in=hiding)
            .order_by('pseudo')[:limit])
