from django.db import models
from django.db.models import Q
from django.utils import timezone

APP_VERSION_PATTERN = r'^[0-9]{1,4}\.[0-9]{1,4}\.[0-9]{1,4}$'
MAX_ANDROID_SDK = 1000


class LoginVersion(models.Model):
    """#37: one login of the release vulubu app, with the versions it sent.

    Anonymous by design: no user, no IP, no device id, and the day only (no time of day),
    so that a row cannot be matched with a user's last login or last visit.
    """

    day = models.DateField(default=timezone.localdate)
    app_version = models.TextField(null=True, blank=True)
    android_sdk = models.SmallIntegerField(null=True, blank=True)

    class Meta:
        db_table = 'stats_login_version'
        indexes = [models.Index(fields=['day'], name='stats_login_version_day_idx')]
        constraints = [
            models.CheckConstraint(
                condition=Q(app_version__isnull=True) | Q(app_version__regex=APP_VERSION_PATTERN),
                name='stats_login_version_app_format',
            ),
            models.CheckConstraint(
                condition=Q(android_sdk__isnull=True) | Q(android_sdk__gte=1, android_sdk__lte=MAX_ANDROID_SDK),
                name='stats_login_version_sdk_range',
            ),
        ]

    def __str__(self):
        return f'{self.day} · {self.app_version or "?"} · SDK {self.android_sdk or "?"}'
