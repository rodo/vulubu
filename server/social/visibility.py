"""Who sees which entry (specifications.md § 3.7, docs/data-model.md § 6.1).

Every query that returns someone else's entries goes through `visible_entries`:
the rule is applied by the server, never only by the app.
"""
from django.db.models import Exists, OuterRef, Q

from accounts.models import Visibility
from entries.models import Entry

from .models import Block, Follow


def follows(viewer, author) -> bool:
    return Follow.objects.filter(follower=viewer, followed=author).exists()


def blocks_between(viewer, user_ref):
    """A block, in either direction, between `viewer` and `user_ref` (a user or an OuterRef)."""
    return Block.objects.filter(Q(blocker=viewer, blocked=user_ref) | Q(blocker=user_ref, blocked=viewer))


def visible_entries(viewer):
    """Entries `viewer` may read: theirs, public ones, and 'followers' ones of the people they follow;
    never those of someone blocked, in either direction (SOC-8)."""
    i_follow_author = Exists(Follow.objects.filter(follower=viewer, followed=OuterRef('user_id')))
    blocked = Exists(blocks_between(viewer, OuterRef('user_id')))
    return Entry.objects.filter(deleted_at__isnull=True, user__is_active=True).filter(
        Q(user=viewer)
        | (~blocked & (Q(visibility=Visibility.PUBLIC) | (Q(visibility=Visibility.FOLLOWERS) & i_follow_author)))
    )


def shared_entries():
    """Entries counted in community figures, whoever reads them (never the private ones)."""
    return Entry.objects.filter(deleted_at__isnull=True, visibility__in=[Visibility.FOLLOWERS, Visibility.PUBLIC],
                                user__is_active=True)
