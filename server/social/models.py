from django.conf import settings
from django.db import models
from django.db.models import F, Q
from django.db.models.functions import Now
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


class Report(models.Model):
    """SOC-8: a user or an entry reported to the moderators (docs/data-model.md § 4.3)."""

    class Reason(models.TextChoices):
        SPAM = 'spam', _('spam')
        ABUSE = 'abuse', _('abuse')
        SPOILER = 'spoiler', _('spoiler')
        OTHER = 'other', _('other')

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
    reason = models.TextField(_('reason'), choices=Reason.choices)
    comment = models.TextField(_('comment'), blank=True, default='', db_default='')
    status = models.TextField(_('status'), choices=State.choices, default=State.OPEN, db_default=State.OPEN)
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())
    resolved_at = models.DateTimeField(_('resolved at'), null=True, blank=True)

    class Meta:
        verbose_name = _('report')
        verbose_name_plural = _('reports')
        constraints = [
            models.CheckConstraint(condition=Q(reason__in=['spam', 'abuse', 'spoiler', 'other']),
                                   name='social_report_reason_valid'),
            models.CheckConstraint(condition=Q(comment__length__lte=1000), name='social_report_comment_length'),
            models.CheckConstraint(condition=Q(status__in=['open', 'dismissed', 'actioned']),
                                   name='social_report_status_valid'),
            # Exactly one target: num_nonnulls(target_user_id, target_entry_id) = 1.
            models.CheckConstraint(
                condition=(Q(target_user__isnull=False, target_entry__isnull=True)
                           | Q(target_user__isnull=True, target_entry__isnull=False)),
                name='social_report_one_target',
            ),
        ]
        indexes = [
            models.Index(fields=['created_at'], condition=Q(status='open'), name='social_report_open_idx'),
            models.Index(fields=['reporter'], name='social_report_reporter_idx'),
            models.Index(fields=['target_user'], name='social_report_target_user_idx'),
            models.Index(fields=['target_entry'], name='social_report_target_entry_idx'),
        ]

    def __str__(self):
        return f'{self.reason} ({self.status})'
