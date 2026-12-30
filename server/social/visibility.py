"""Who sees which entry (specifications.md § 3.7, docs/data-model.md § 6.1).

Every query that returns someone else's entries goes through `visible_entries`:
the rule is applied by the server, never only by the app.
"""
from django.db.models import Exists, OuterRef, Q

from accounts.models import Visibility
from entries.models import Entry

from .models import Block, Follow, Friendship


def follows(viewer, author) -> bool:
    return Follow.objects.filter(follower=viewer, followed=author).exists()


def friendships_of(viewer, user_ref):
    """The friendship, if any, between `viewer` and `user_ref` (a user or an OuterRef)."""
    return Friendship.objects.filter(Q(user_a=viewer, user_b=user_ref) | Q(user_a=user_ref, user_b=viewer))


def are_friends(viewer, other) -> bool:
    return viewer.pk != other.pk and friendships_of(viewer, other).exists()


def blocks_between(viewer, user_ref):
    """A block, in either direction, between `viewer` and `user_ref` (a user or an OuterRef)."""
    return Block.objects.filter(Q(blocker=viewer, blocked=user_ref) | Q(blocker=user_ref, blocked=viewer))


def visible_entries(viewer):
    """Entries `viewer` may read: theirs, public ones, and 'friends' ones of their friends (SOC-11,
    decision 34; following someone is not enough); never those of someone blocked, in either
    direction (SOC-8)."""
    friend_of_author = Exists(friendships_of(viewer, OuterRef('user_id')))
    blocked = Exists(blocks_between(viewer, OuterRef('user_id')))
    return Entry.objects.filter(deleted_at__isnull=True, user__is_active=True).filter(
        Q(user=viewer)
        | (~blocked & (Q(visibility=Visibility.PUBLIC) | (Q(visibility=Visibility.FRIENDS) & friend_of_author)))
    )


def shared_entries():
    """Entries counted in community figures, whoever reads them (never the private ones)."""
    return Entry.objects.filter(deleted_at__isnull=True, visibility__in=[Visibility.FRIENDS, Visibility.PUBLIC],
                                user__is_active=True)
