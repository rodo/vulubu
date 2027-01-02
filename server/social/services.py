import secrets
from datetime import timedelta

from django.conf import settings
from django.db import IntegrityError, transaction
from django.db.models import Case, Count, Exists, OuterRef, Q, When
from django.db.models.functions import Now
from django.utils import timezone

from accounts.models import Profile
from catalog.models import Work, WorkType, work_prefetch, work_related
from entries.models import Viewing, latest_viewing

from .models import Block, Follow, FriendRequest, Friendship, Recommendation, Report, ShareLink
from .visibility import are_friends, blocks_between, friendships_of, visible_entries, visible_viewings

WORK_VIEWINGS_LIMIT = 50
ENTRY_RELATED = (*work_related('work__'), 'user__profile')


class CannotFollowSelf(Exception):
    pass


class Blocked(Exception):
    """A block stands between the two accounts."""


class CannotTargetSelf(Exception):
    pass


class NotReportable(Exception):
    """The entry does not exist, or the reporter cannot see it."""


class NotFriends(Exception):
    """Some recipients are not my friends (SOC-11)."""

    def __init__(self, pseudos):
        super().__init__(pseudos)
        self.pseudos = pseudos


class TooSoon(Exception):
    """My last request to this user was declined less than FRIEND_REQUEST_RETRY_DAYS ago."""


class DailyLimit(Exception):
    """The sender would go over RECOMMENDATIONS_DAILY_LIMIT."""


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
    """SOC-8, idempotent: the follows, the friendship and the friend requests end in both
    directions, in the same transaction."""
    if viewer.pk == target.pk:
        raise CannotTargetSelf()
    with transaction.atomic():
        _, created = Block.objects.get_or_create(blocker=viewer, blocked=target)
        Follow.objects.filter(Q(follower=viewer, followed=target) | Q(follower=target, followed=viewer)).delete()
        friendships_of(viewer, target).delete()
        FriendRequest.objects.filter(Q(sender=viewer, recipient=target) | Q(sender=target, recipient=viewer)).delete()
    return created


def unblock(viewer, target) -> None:
    Block.objects.filter(blocker=viewer, blocked=target).delete()


def report(viewer, reason: str, comment: str, target_user=None, entry_id=None, recommendation_id=None,
           work_id=None) -> Report:
    """SOC-8: a user, an entry the reporter can see (its shared note), or a recommendation
    they received (its message, SOC-10), for the moderators."""
    if target_user is not None:
        if target_user.pk == viewer.pk:
            raise CannotTargetSelf()
        return Report.objects.create(reporter=viewer, target_user=target_user, reason=reason, comment=comment)
    if work_id is not None:
        # Issue #39: a wrong publisher or collection of the shared catalogue.
        work = Work.objects.filter(pk=work_id).first()
        if work is None:
            raise NotReportable()
        return Report.objects.create(reporter=viewer, target_work=work, reason=reason, comment=comment)
    if recommendation_id is not None:
        recommendation = Recommendation.objects.filter(pk=recommendation_id, recipient=viewer).first()
        if recommendation is None:
            raise NotReportable()
        return Report.objects.create(reporter=viewer, target_recommendation=recommendation, reason=reason,
                                     comment=comment)
    entry = visible_entries(viewer).filter(pk=entry_id).exclude(user=viewer).first()
    if entry is None:
        raise NotReportable()
    return Report.objects.create(reporter=viewer, target_entry=entry, reason=reason, comment=comment)


def following_ids(viewer, among=None) -> set[int]:
    qs = Follow.objects.filter(follower=viewer)
    if among is not None:
        qs = qs.filter(followed_id__in=among)
    return set(qs.values_list('followed_id', flat=True))


def _with_latest_viewing(queryset, viewer):
    """Issue #139: each entry with its author's latest viewing of the work, if `viewer` may see it."""
    return queryset.annotate(latest_viewing=latest_viewing(visible_viewings(viewer)))


def feed(viewer, work_type=None):
    """SOC-2: what the people I follow shared, newest first."""
    qs = (visible_entries(viewer)
          .filter(user__followers__follower=viewer)
          .exclude(user=viewer))
    if work_type:
        qs = qs.filter(work_type=work_type)
    return _with_latest_viewing(qs.select_related(*ENTRY_RELATED).prefetch_related(work_prefetch('work__')), viewer)


def user_entries(viewer, author, work_type=None):
    qs = visible_entries(viewer).filter(user=author)
    if work_type:
        qs = qs.filter(work_type=work_type)
    return _with_latest_viewing(qs.select_related(*ENTRY_RELATED).prefetch_related(work_prefetch('work__')), viewer)


def work_entries(viewer, work):
    """SOC-3: the entries of a work that I may read (others show their shared note)."""
    return _with_latest_viewing(
        visible_entries(viewer).filter(work=work).select_related(*ENTRY_RELATED).prefetch_related(work_prefetch('work__')),
        viewer)


def work_viewings(viewer, work, limit=WORK_VIEWINGS_LIMIT):
    """Issue #139: the latest viewing of each person whose viewings I may read: mine first, then
    my friends', then the others', newest first."""
    latest = (visible_viewings(viewer).filter(work=work)
              .order_by('user_id', '-created_at', '-id').distinct('user_id').values('pk'))
    friend = Exists(friendships_of(viewer, OuterRef('user_id')))
    return list(Viewing.objects.filter(pk__in=latest)
                .annotate(is_friend=friend)
                .select_related('user__profile')
                .order_by(Case(When(user=viewer, then=0), When(is_friend=True, then=1), default=2),
                          '-created_at', '-id')[:limit])


def shared_entry(viewer, entry_id):
    """One entry I may read, as on a list (#34); None when it is hidden from me or does not exist."""
    return _with_latest_viewing(
        visible_entries(viewer).filter(pk=entry_id).select_related(*ENTRY_RELATED).prefetch_related(work_prefetch('work__')),
        viewer).first()


def profile_figures(viewer, profile) -> dict:
    counts = visible_entries(viewer).filter(user=profile.user).aggregate(
        **{t: Count('id', filter=Q(work_type=t)) for t in WorkType.values}
    )
    return {
        'friends_count': _friends_count(profile.user),
        'followers_count': Follow.objects.filter(followed=profile.user).count(),
        'following_count': Follow.objects.filter(follower=profile.user).count(),
        'entry_counts': counts,
    }


def _friends_count(user) -> int:
    return Friendship.objects.filter(Q(user_a=user) | Q(user_b=user)).count()


def search(viewer, query: str, limit: int = 20):
    """Nobody I blocked, nor anybody who blocked me."""
    hidden = Block.objects.filter(blocker=viewer).values('blocked')
    hiding = Block.objects.filter(blocked=viewer).values('blocker')
    return (Profile.objects.select_related('user')
            .filter(pseudo__istartswith=query, user__is_active=True)
            .exclude(user=viewer).exclude(user__in=hidden).exclude(user__in=hiding)
            .order_by('pseudo')[:limit])


# ── Friends (SOC-11, decision 34) ─────────────────────────────────

def friends(viewer):
    """My friends' active profiles, by pseudo. A block ends a friendship (SOC-8); one made
    another way (the admin) hides it all the same."""
    mine = Friendship.objects.filter(Q(user_a=viewer, user_b=OuterRef('user_id'))
                                     | Q(user_b=viewer, user_a=OuterRef('user_id')))
    return (Profile.objects.select_related('user')
            .filter(user__is_active=True).filter(Exists(mine))
            .exclude(Exists(blocks_between(viewer, OuterRef('user_id'))))
            .order_by('pseudo'))


def friend_ids(viewer, among) -> set[int]:
    rows = Friendship.objects.filter(Q(user_a=viewer, user_b_id__in=among) | Q(user_b=viewer, user_a_id__in=among))
    return {b if a == viewer.pk else a for a, b in rows.values_list('user_a_id', 'user_b_id')}


def friend_request_state(viewer, other) -> str:
    """For a profile: `sent` (pending, mine), `received` (pending, theirs) or `none`. A request I
    declined, or one declined by the other, shows as `none` (a refusal is silent)."""
    pending = FriendRequest.objects.filter(status=FriendRequest.State.PENDING)
    if pending.filter(sender=viewer, recipient=other).exists():
        return 'sent'
    if pending.filter(sender=other, recipient=viewer).exists():
        return 'received'
    return 'none'


def _befriend(one, other) -> None:
    """Friends, and following each other (decision 34); the requests between them are answered."""
    Friendship.objects.get_or_create(**Friendship.pair(one, other))
    for follower, followed in ((one, other), (other, one)):
        Follow.objects.get_or_create(follower=follower, followed=followed)
    FriendRequest.objects.filter(Q(sender=one, recipient=other) | Q(sender=other, recipient=one)).delete()


@transaction.atomic
def ask_friend(viewer, target) -> str:
    """Send a friend request, idempotent. If they already asked me, this accepts theirs.
    Returns `friends` or `sent`."""
    if viewer.pk == target.pk:
        raise CannotFollowSelf()
    if blocks_between(viewer, target).exists():
        raise Blocked()
    if are_friends(viewer, target):
        return 'friends'
    theirs = (FriendRequest.objects.select_for_update()
              .filter(sender=target, recipient=viewer, status=FriendRequest.State.PENDING).first())
    if theirs is not None:
        _befriend(viewer, target)
        return 'friends'
    mine = FriendRequest.objects.select_for_update().filter(sender=viewer, recipient=target).first()
    if mine is None:
        try:
            with transaction.atomic():
                FriendRequest.objects.create(sender=viewer, recipient=target)
        except IntegrityError:
            pass  # sent at the same moment by another call
        return 'sent'
    if mine.status == FriendRequest.State.DECLINED:
        retry = mine.answered_at + timedelta(days=settings.FRIEND_REQUEST_RETRY_DAYS)
        if timezone.now() < retry:
            raise TooSoon()
        mine.status, mine.answered_at, mine.created_at = FriendRequest.State.PENDING, None, timezone.now()
        mine.save(update_fields=['status', 'answered_at', 'created_at'])
    return 'sent'


def cancel_friend_request(viewer, target) -> str:
    """Cancel my pending request only, never a friendship: if they accepted meanwhile, we stay
    friends. Returns `friends` or `none`."""
    with transaction.atomic():
        FriendRequest.objects.filter(sender=viewer, recipient=target, status=FriendRequest.State.PENDING).delete()
        return 'friends' if friendships_of(viewer, target).exists() else 'none'


def unfriend(viewer, target) -> None:
    """Cancel my pending request, or end the friendship (follows stay). Silent for the other."""
    with transaction.atomic():
        friendships_of(viewer, target).delete()
        FriendRequest.objects.filter(sender=viewer, recipient=target, status=FriendRequest.State.PENDING).delete()


def friend_requests(viewer):
    """Requests I received and have not answered, newest first; none from an inactive or blocked sender."""
    blocked = Block.objects.filter(Q(blocker=viewer, blocked=OuterRef('sender_id'))
                                   | Q(blocker=OuterRef('sender_id'), blocked=viewer))
    return (FriendRequest.objects
            .filter(recipient=viewer, status=FriendRequest.State.PENDING, sender__is_active=True)
            .exclude(Exists(blocked))
            .select_related('sender__profile')
            .order_by('-created_at', '-id'))


@transaction.atomic
def answer_friend_request(viewer, request_id, accepted: bool) -> bool:
    """Accept or decline a request I received. False if unknown (or no longer pending)."""
    request = friend_requests(viewer).select_for_update(of=('self',)).filter(pk=request_id).first()
    if request is None:
        return False
    if accepted:
        _befriend(viewer, request.sender)
    else:
        request.status, request.answered_at = FriendRequest.State.DECLINED, timezone.now()
        request.save(update_fields=['status', 'answered_at'])
    return True


# ── Recommendations (SOC-10) ──────────────────────────────────────

def pending_recipient_ids(sender, work) -> set[int]:
    return set(Recommendation.objects.filter(sender=sender, work=work, status=Recommendation.State.PENDING)
               .values_list('recipient_id', flat=True))


@transaction.atomic
def recommend(sender, work, pseudos: list[str], message: str) -> int:
    """Recommend `work` to friends (SOC-11). Those who already have it pending from me are
    skipped (and counted as sent); an unknown pseudo or someone not my friend refuses the whole send,
    and so does going over the daily cap. Returns the number of recipients."""
    wanted = {p.lower() for p in pseudos}
    recipients = {p.pseudo.lower(): p.user for p in friends(sender) if p.pseudo.lower() in wanted}
    missing = sorted(p for p in pseudos if p.lower() not in recipients)
    if missing:
        raise NotFriends(missing)
    # Locks my account row, so that two sends at once cannot both pass the cap.
    type(sender).objects.select_for_update().filter(pk=sender.pk).first()
    since = timezone.now() - timedelta(days=1)
    sent_today = Recommendation.objects.filter(sender=sender, created_at__gte=since).count()
    already = pending_recipient_ids(sender, work)
    new = [user for user in recipients.values() if user.pk not in already]
    if sent_today + len(new) > settings.RECOMMENDATIONS_DAILY_LIMIT:
        raise DailyLimit()
    Recommendation.objects.bulk_create(
        [Recommendation(sender=sender, recipient=user, work=work, message=message) for user in new])
    return len(recipients)


def inbox(viewer):
    """My pending recommendations, newest first; nothing from an inactive or blocked sender."""
    blocked = Block.objects.filter(Q(blocker=viewer, blocked=OuterRef('sender_id'))
                                   | Q(blocker=OuterRef('sender_id'), blocked=viewer))
    return (Recommendation.objects
            .filter(recipient=viewer, status=Recommendation.State.PENDING, sender__is_active=True)
            .exclude(Exists(blocked))
            .select_related('sender__profile', *work_related('work__'))
            .prefetch_related(work_prefetch('work__'))
            .order_by('-created_at', '-id'))


def answer(viewer, recommendation_id, accepted: bool) -> bool:
    """Accept (already in my list) or decline one of my pending recommendations. False if unknown."""
    state = Recommendation.State.ACCEPTED if accepted else Recommendation.State.DECLINED
    return bool(inbox(viewer).filter(pk=recommendation_id).update(status=state, answered_at=Now()))


def accept_for_entry(user, work) -> int:
    """An entry of mine for `work` reached the server: its pending recommendations are accepted,
    whichever way the entry was created (accept flow, quick-add, search)."""
    return (Recommendation.objects.filter(recipient=user, work=work, status=Recommendation.State.PENDING)
            .update(status=Recommendation.State.ACCEPTED, answered_at=Now()))


# ── Share outside vulubu (issue #126) ───────────────────────────────

def new_share_token() -> str:
    return ''.join(secrets.choice(ShareLink.TOKEN_ALPHABET) for _ in range(ShareLink.TOKEN_LENGTH))


def create_share_link(entry) -> ShareLink:
    """A new public link to the work of `entry`, with a copy of its shared note and personal
    rating; one per share. The review and the tags never leave the entry."""
    now = timezone.now()
    for _attempt in range(5):  # 62^8 tokens: a collision is very unlikely, never retried long
        try:
            with transaction.atomic():
                return ShareLink.objects.create(
                    token=new_share_token(), sharer_id=entry.user_id, work_id=entry.work_id,
                    shared_note=entry.shared_note, rating_personal=entry.rating_personal,
                    created_at=now, expires_at=now + timedelta(days=settings.SHARE_LINK_DAYS),
                )
        except IntegrityError:
            continue
    raise RuntimeError('no free share token')


def share_link_for_page(token: str):
    """The link behind `/s/<token>/` with its work, or None when unknown or when the sharer's
    account is no longer active. An expired link is returned: the page says it has expired."""
    if len(token) != ShareLink.TOKEN_LENGTH or not token.isascii() or not token.isalnum():
        return None
    return (ShareLink.objects.filter(token=token, sharer__is_active=True)
            .select_related('sharer__profile', *work_related('work__')).first())


def purge_share_links() -> int:
    """Delete the expired links (nightly)."""
    deleted, _ = ShareLink.objects.filter(expires_at__lte=Now()).delete()
    return deleted
