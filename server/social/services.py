from datetime import timedelta

from django.conf import settings
from django.db import IntegrityError, transaction
from django.db.models import Count, Exists, OuterRef, Q
from django.db.models.functions import Now
from django.utils import timezone

from accounts.models import Profile
from catalog.models import Work, WorkType, work_prefetch, work_related

from .models import Block, Follow, Recommendation, Report
from .visibility import blocks_between, visible_entries

ENTRY_RELATED = (*work_related('work__'), 'user__profile')


class CannotFollowSelf(Exception):
    pass


class Blocked(Exception):
    """A block stands between the two accounts."""


class CannotTargetSelf(Exception):
    pass


class NotReportable(Exception):
    """The entry does not exist, or the reporter cannot see it."""


class NotMutual(Exception):
    """Some recipients are not mutual follows (or a block stands between)."""

    def __init__(self, pseudos):
        super().__init__(pseudos)
        self.pseudos = pseudos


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
    """SOC-8, idempotent: the follows end in both directions, in the same transaction."""
    if viewer.pk == target.pk:
        raise CannotTargetSelf()
    with transaction.atomic():
        _, created = Block.objects.get_or_create(blocker=viewer, blocked=target)
        Follow.objects.filter(Q(follower=viewer, followed=target) | Q(follower=target, followed=viewer)).delete()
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


def feed(viewer, work_type=None):
    """SOC-2: what the people I follow shared, newest first."""
    qs = (visible_entries(viewer)
          .filter(user__followers__follower=viewer)
          .exclude(user=viewer))
    if work_type:
        qs = qs.filter(work_type=work_type)
    return qs.select_related(*ENTRY_RELATED).prefetch_related(work_prefetch('work__'))


def user_entries(viewer, author, work_type=None):
    qs = visible_entries(viewer).filter(user=author)
    if work_type:
        qs = qs.filter(work_type=work_type)
    return qs.select_related(*ENTRY_RELATED).prefetch_related(work_prefetch('work__'))


def work_entries(viewer, work):
    """SOC-3: the entries of a work that I may read (others show their shared note)."""
    return visible_entries(viewer).filter(work=work).select_related(*ENTRY_RELATED).prefetch_related(work_prefetch('work__'))


def shared_entry(viewer, entry_id):
    """One entry I may read, as on a list (#34); None when it is hidden from me or does not exist."""
    return visible_entries(viewer).filter(pk=entry_id).select_related(*ENTRY_RELATED).prefetch_related(work_prefetch('work__')).first()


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


# ── Recommendations (SOC-10) ──────────────────────────────────────

def mutual_follows(viewer):
    """The active profiles I follow and who follow me back; a block ends both follows (SOC-8)."""
    follows_me = Follow.objects.filter(follower=OuterRef('user_id'), followed=viewer)
    return (Profile.objects.select_related('user')
            .filter(user__is_active=True, user__followers__follower=viewer)
            .filter(Exists(follows_me))
            .exclude(user__in=Block.objects.filter(blocker=viewer).values('blocked'))
            .exclude(user__in=Block.objects.filter(blocked=viewer).values('blocker'))
            .order_by('pseudo'))


def pending_recipient_ids(sender, work) -> set[int]:
    return set(Recommendation.objects.filter(sender=sender, work=work, status=Recommendation.State.PENDING)
               .values_list('recipient_id', flat=True))


@transaction.atomic
def recommend(sender, work, pseudos: list[str], message: str) -> int:
    """Recommend `work` to mutual follows. Those who already have it pending from me are
    skipped (and counted as sent); an unknown or non-mutual pseudo refuses the whole send,
    and so does going over the daily cap. Returns the number of recipients."""
    wanted = {p.lower() for p in pseudos}
    friends = {p.pseudo.lower(): p.user for p in mutual_follows(sender) if p.pseudo.lower() in wanted}
    missing = sorted(p for p in pseudos if p.lower() not in friends)
    if missing:
        raise NotMutual(missing)
    # Locks my account row, so that two sends at once cannot both pass the cap.
    type(sender).objects.select_for_update().filter(pk=sender.pk).first()
    since = timezone.now() - timedelta(days=1)
    sent_today = Recommendation.objects.filter(sender=sender, created_at__gte=since).count()
    already = pending_recipient_ids(sender, work)
    new = [user for user in friends.values() if user.pk not in already]
    if sent_today + len(new) > settings.RECOMMENDATIONS_DAILY_LIMIT:
        raise DailyLimit()
    Recommendation.objects.bulk_create(
        [Recommendation(sender=sender, recipient=user, work=work, message=message) for user in new])
    return len(friends)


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
