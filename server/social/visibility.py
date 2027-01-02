"""Who sees which entry (specifications.md § 3.7, docs/data-model.md § 6.1).

Every query that returns someone else's entries goes through `visible_entries`:
the rule is applied by the server, never only by the app.
"""
from django.contrib.postgres.fields import ArrayField
from django.db.models import Exists, F, Func, OuterRef, Q, TextField

from accounts.models import Visibility
from entries.models import Entry, Viewing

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


def shown_by_author():
    """The author shows this kind of work in their vulubu (issue #146): an entry of a type they
    turned off is hidden everywhere they appear, never deleted."""
    as_array = Func(F('work_type'), template='ARRAY[%(expressions)s]', output_field=ArrayField(TextField()))
    return Q(user__profile__work_types__isnull=True) | Q(user__profile__work_types__contains=as_array)


def visible_entries(viewer):
    """Entries `viewer` may read: theirs, public ones, and 'friends' ones of their friends (SOC-11,
    decision 34; following someone is not enough); never those of someone blocked, in either
    direction (SOC-8); never a kind of work its author turned off (issue #146)."""
    friend_of_author = Exists(friendships_of(viewer, OuterRef('user_id')))
    blocked = Exists(blocks_between(viewer, OuterRef('user_id')))
    return Entry.objects.filter(deleted_at__isnull=True, user__is_active=True).filter(shown_by_author()).filter(
        Q(user=viewer)
        | (~blocked & (Q(visibility=Visibility.PUBLIC) | (Q(visibility=Visibility.FRIENDS) & friend_of_author)))
    )


def shared_entries():
    """Entries counted in community figures, whoever reads them (never the private ones)."""
    return Entry.objects.filter(deleted_at__isnull=True, visibility__in=[Visibility.FRIENDS, Visibility.PUBLIC],
                                user__is_active=True)


def visible_viewings(viewer):
    """Issue #139: viewings `viewer` may read. The author's default visibility decides, read now
    (a viewing has none of its own): theirs, public ones, 'friends' ones of their friends; never
    those of someone blocked, in either direction, nor a kind of work its author turned off."""
    friend_of_author = Exists(friendships_of(viewer, OuterRef('user_id')))
    blocked = Exists(blocks_between(viewer, OuterRef('user_id')))
    visibility = 'user__profile__default_visibility'
    return Viewing.objects.filter(user__is_active=True).filter(shown_by_author()).filter(
        Q(user=viewer)
        | (~blocked & (Q(**{visibility: Visibility.PUBLIC})
                       | (Q(**{visibility: Visibility.FRIENDS}) & friend_of_author)))
    )
