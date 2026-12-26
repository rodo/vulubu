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
