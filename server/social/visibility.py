"""Who sees which entry (specifications.md § 3.7, docs/data-model.md § 6.1).

Every query that returns someone else's entries goes through `visible_entries`:
the rule is applied by the server, never only by the app.
"""
from django.db.models import Exists, OuterRef, Q

from accounts.models import Visibility
from entries.models import Entry

from .models import Follow


def follows(viewer, author) -> bool:
    return Follow.objects.filter(follower=viewer, followed=author).exists()


def visible_entries(viewer):
    """Entries `viewer` may read: theirs, public ones, and 'followers' ones of the people they follow."""
    i_follow_author = Exists(Follow.objects.filter(follower=viewer, followed=OuterRef('user_id')))
    return Entry.objects.filter(deleted_at__isnull=True, user__is_active=True).filter(
        Q(user=viewer)
        | Q(visibility=Visibility.PUBLIC)
        | (Q(visibility=Visibility.FOLLOWERS) & i_follow_author)
    )


def shared_entries():
    """Entries counted in community figures, whoever reads them (never the private ones)."""
    return Entry.objects.filter(deleted_at__isnull=True, visibility__in=[Visibility.FOLLOWERS, Visibility.PUBLIC],
                                user__is_active=True)
