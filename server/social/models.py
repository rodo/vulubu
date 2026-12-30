from django.conf import settings
from django.db import models
from django.db.models import F, Q
from django.db.models.functions import Now
from django.utils import timezone
from django.utils.translation import gettext_lazy as _


class Follow(models.Model):
    """SOC-1: asymmetric subscription (docs/data-model.md § 4.1)."""

    follower = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name='following',
                                 db_index=False)
    followed = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name='followers',
                                 db_index=False)
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())

    class Meta:
        verbose_name = _('follow')
        verbose_name_plural = _('follows')
        constraints = [
            # Also the index on follower_id.
            models.UniqueConstraint(fields=['follower', 'followed'], name='social_follow_uniq'),
            models.CheckConstraint(condition=~Q(follower=F('followed')), name='social_follow_not_self'),
        ]
        indexes = [models.Index(fields=['followed'], name='social_follow_followed_idx')]

    def __str__(self):
        return f'{self.follower_id} → {self.followed_id}'


class Block(models.Model):
    """SOC-8: `blocker` no longer sees `blocked`, nor the other way round (docs/data-model.md § 4.2)."""

    blocker = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name='blocking',
                                db_index=False)
    blocked = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name='blocked_by',
                                db_index=False)
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())

    class Meta:
        verbose_name = _('block')
        verbose_name_plural = _('blocks')
        constraints = [
            # Also the index on blocker_id.
            models.UniqueConstraint(fields=['blocker', 'blocked'], name='social_block_uniq'),
            models.CheckConstraint(condition=~Q(blocker=F('blocked')), name='social_block_not_self'),
        ]
        indexes = [models.Index(fields=['blocked'], name='social_block_blocked_idx')]

    def __str__(self):
        return f'{self.blocker_id} ⊘ {self.blocked_id}'


class Friendship(models.Model):
    """SOC-11: two users who accepted each other (docs/data-model.md § 4.5).

    A pair is stored once, smaller id first, so a single unique constraint covers both directions.
    """

    user_a = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name='+',
                               db_index=False)
    user_b = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name='+',
                               db_index=False)
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())

    class Meta:
        verbose_name = _('friendship')
        verbose_name_plural = _('friendships')
        constraints = [
            # Also the index on user_a_id.
            models.UniqueConstraint(fields=['user_a', 'user_b'], name='social_friendship_uniq'),
            models.CheckConstraint(condition=Q(user_a__lt=F('user_b')), name='social_friendship_ordered'),
        ]
        indexes = [models.Index(fields=['user_b'], name='social_friendship_user_b_idx')]

    @staticmethod
    def pair(one, other) -> dict:
        """The (user_a, user_b) of two users, as stored."""
        low, high = sorted([one.pk, other.pk])
        return {'user_a_id': low, 'user_b_id': high}

    def __str__(self):
        return f'{self.user_a_id} ⇄ {self.user_b_id}'


class FriendRequest(models.Model):
    """SOC-11: a friend request (docs/data-model.md § 4.6). Accepted or cancelled, the row goes;
    declined, it stays with `answered_at`, so that a new request waits FRIEND_REQUEST_RETRY_DAYS."""

    class State(models.TextChoices):
        PENDING = 'pending', _('pending')
        DECLINED = 'declined', _('declined')

    sender = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE,
                               related_name='friend_requests_sent', db_index=False)
    recipient = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE,
                                  related_name='friend_requests_received', db_index=False)
    status = models.TextField(_('status'), choices=State.choices, default=State.PENDING,
                              db_default=State.PENDING)
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())
    answered_at = models.DateTimeField(_('answered at'), null=True, blank=True)

    class Meta:
        verbose_name = _('friend request')
        verbose_name_plural = _('friend requests')
        constraints = [
            # One row per direction (also the index on sender_id): a new request reuses it.
            models.UniqueConstraint(fields=['sender', 'recipient'], name='social_friend_request_uniq'),
            models.CheckConstraint(condition=~Q(sender=F('recipient')), name='social_friend_request_not_self'),
            models.CheckConstraint(condition=Q(status__in=['pending', 'declined']),
                                   name='social_friend_request_status_valid'),
            # Answered exactly when declined.
            models.CheckConstraint(
                condition=(Q(status='pending', answered_at__isnull=True)
                           | Q(status='declined', answered_at__isnull=False)),
                name='social_friend_request_answered_at',
            ),
        ]
        indexes = [
            # Requests I received, and their badge.
            models.Index(fields=['recipient', 'created_at'], condition=Q(status='pending'),
                         name='social_friendreq_inbox_idx'),
        ]

    def __str__(self):
        return f'{self.sender_id} → {self.recipient_id} ({self.status})'


class Report(models.Model):
    """SOC-8: a user, an entry, a recommendation or a work's information reported to the moderators
    (docs/data-model.md § 4.3)."""

    class Reason(models.TextChoices):
        SPAM = 'spam', _('spam')
        ABUSE = 'abuse', _('abuse')
        SPOILER = 'spoiler', _('spoiler')
        OTHER = 'other', _('other')
        # Issue #39: a book's publisher or collection.
        WRONG_INFO = 'wrong_info', _('wrong information')

    class State(models.TextChoices):
        OPEN = 'open', _('open')
        DISMISSED = 'dismissed', _('dismissed')
        ACTIONED = 'actioned', _('actioned')

    reporter = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.SET_NULL, null=True, blank=True,
                                 related_name='reports_made', db_index=False)
    target_user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, null=True, blank=True,
                                    related_name='reports_received', db_index=False)
    target_entry = models.ForeignKey('entries.Entry', on_delete=models.CASCADE, null=True, blank=True,
                                     related_name='reports', db_index=False)
    target_recommendation = models.ForeignKey('social.Recommendation', on_delete=models.CASCADE, null=True,
                                              blank=True, related_name='reports', db_index=False)
    target_work = models.ForeignKey('catalog.Work', on_delete=models.CASCADE, null=True, blank=True,
                                    related_name='reports', db_index=False)
    reason = models.TextField(_('reason'), choices=Reason.choices)
    comment = models.TextField(_('comment'), blank=True, default='', db_default='')
    status = models.TextField(_('status'), choices=State.choices, default=State.OPEN, db_default=State.OPEN)
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())
    resolved_at = models.DateTimeField(_('resolved at'), null=True, blank=True)

    class Meta:
        verbose_name = _('report')
        verbose_name_plural = _('reports')
        constraints = [
            models.CheckConstraint(condition=Q(reason__in=['spam', 'abuse', 'spoiler', 'other', 'wrong_info']),
                                   name='social_report_reason_valid'),
            models.CheckConstraint(condition=Q(comment__length__lte=1000), name='social_report_comment_length'),
            models.CheckConstraint(condition=Q(status__in=['open', 'dismissed', 'actioned']),
                                   name='social_report_status_valid'),
            # Exactly one target:
            # num_nonnulls(target_user_id, target_entry_id, target_recommendation_id, target_work_id) = 1.
            models.CheckConstraint(
                condition=(Q(target_user__isnull=False, target_entry__isnull=True,
                             target_recommendation__isnull=True, target_work__isnull=True)
                           | Q(target_user__isnull=True, target_entry__isnull=False,
                               target_recommendation__isnull=True, target_work__isnull=True)
                           | Q(target_user__isnull=True, target_entry__isnull=True,
                               target_recommendation__isnull=False, target_work__isnull=True)
                           | Q(target_user__isnull=True, target_entry__isnull=True,
                               target_recommendation__isnull=True, target_work__isnull=False)),
                name='social_report_one_target',
            ),
        ]
        indexes = [
            models.Index(fields=['created_at'], condition=Q(status='open'), name='social_report_open_idx'),
            models.Index(fields=['reporter'], name='social_report_reporter_idx'),
            models.Index(fields=['target_user'], name='social_report_target_user_idx'),
            models.Index(fields=['target_entry'], name='social_report_target_entry_idx'),
            models.Index(fields=['target_recommendation'], name='social_report_target_reco_idx'),
            models.Index(fields=['target_work'], name='social_report_target_work_idx'),
        ]

    def __str__(self):
        return f'{self.reason} ({self.status})'


class Recommendation(models.Model):
    """SOC-10: a work recommended to a friend (SOC-11) (docs/data-model.md § 4.4).

    The sender never learns the outcome. Answered rows are kept.
    """

    MESSAGE_MAX = 280

    class State(models.TextChoices):
        PENDING = 'pending', _('pending')
        ACCEPTED = 'accepted', _('accepted')
        DECLINED = 'declined', _('declined')

    sender = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE,
                               related_name='recommendations_sent', db_index=False)
    recipient = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE,
                                  related_name='recommendations_received', db_index=False)
    work = models.ForeignKey('catalog.Work', on_delete=models.CASCADE, related_name='recommendations',
                             db_index=False)
    message = models.TextField(_('message'), blank=True, default='', db_default='')
    status = models.TextField(_('status'), choices=State.choices, default=State.PENDING,
                              db_default=State.PENDING)
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())
    answered_at = models.DateTimeField(_('answered at'), null=True, blank=True)

    class Meta:
        verbose_name = _('recommendation')
        verbose_name_plural = _('recommendations')
        constraints = [
            models.CheckConstraint(condition=Q(message__length__lte=280), name='social_reco_message_length'),
            models.CheckConstraint(condition=Q(status__in=['pending', 'accepted', 'declined']),
                                   name='social_reco_status_valid'),
            models.CheckConstraint(condition=~Q(sender=F('recipient')), name='social_reco_not_self'),
            # Answered exactly when it is no longer pending.
            models.CheckConstraint(
                condition=(Q(status='pending', answered_at__isnull=True)
                           | (~Q(status='pending') & Q(answered_at__isnull=False))),
                name='social_reco_answered_at',
            ),
            # At most one pending recommendation per (sender, recipient, work).
            models.UniqueConstraint(fields=['sender', 'recipient', 'work'], condition=Q(status='pending'),
                                    name='social_reco_pending_uniq'),
        ]
        indexes = [
            # The inbox and its badge.
            models.Index(fields=['recipient', 'created_at'], condition=Q(status='pending'),
                         name='social_reco_inbox_idx'),
            # The daily cap of a sender.
            models.Index(fields=['sender', 'created_at'], name='social_reco_sender_idx'),
            models.Index(fields=['work'], name='social_reco_work_idx'),
        ]

    def __str__(self):
        return f'{self.sender_id} → {self.recipient_id}: {self.work_id} ({self.status})'


class ShareLink(models.Model):
    """Issue #126: a public link to a work, made each time a user shares one of their entries
    outside vulubu (docs/data-model.md § 4.7).

    A snapshot: the shared note and the personal rating are copied when the link is made, so
    editing or deleting the entry later changes nothing on the page. Valid `SHARE_LINK_DAYS`
    days, then the page answers 410 and the nightly purge deletes the row.
    """

    TOKEN_LENGTH = 8
    TOKEN_ALPHABET = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789'

    token = models.TextField(primary_key=True)
    sharer = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name='share_links',
                               db_index=False)
    work = models.ForeignKey('catalog.Work', on_delete=models.CASCADE, related_name='share_links',
                             db_index=False)
    shared_note = models.TextField(_('shared note'), blank=True, default='', db_default='')
    rating_personal = models.SmallIntegerField(_('personal rating'), null=True, blank=True)
    # Not auto_now_add: the service sets it with expires_at, from the same instant.
    created_at = models.DateTimeField(default=timezone.now, editable=False, db_default=Now())
    expires_at = models.DateTimeField(_('expires at'))

    class Meta:
        verbose_name = _('share link')
        verbose_name_plural = _('share links')
        constraints = [
            models.CheckConstraint(condition=Q(token__regex=r'^[A-Za-z0-9]{8}$'), name='social_share_token_format'),
            models.CheckConstraint(condition=Q(shared_note__length__lte=5000), name='social_share_note_length'),
            models.CheckConstraint(condition=Q(rating_personal__gte=0, rating_personal__lte=5),
                                   name='social_share_rating_range'),
            models.CheckConstraint(condition=Q(expires_at__gt=F('created_at')), name='social_share_expires_after'),
        ]
        indexes = [
            # The share throttle of a user, and their data (export, deletion).
            models.Index(fields=['sharer', 'created_at'], name='social_share_sharer_idx'),
            models.Index(fields=['work'], name='social_share_work_idx'),
            # The nightly purge.
            models.Index(fields=['expires_at'], name='social_share_expires_idx'),
        ]

    def __str__(self):
        return f'{self.token}: {self.work_id} by {self.sharer_id}'
