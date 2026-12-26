from datetime import timedelta

from django.core.cache import cache
from django.db.models import Q
from django.utils import timezone
from rest_framework_simplejwt.authentication import JWTAuthentication

from .models import Profile

SEEN_EVERY = timedelta(hours=1)


class TrackingJWTAuthentication(JWTAuthentication):
    """JWT authentication that records `last_seen_at`, at most once an hour per user.

    "Active users" of the admin dashboard (ADM-1) are counted from it.
    """

    def authenticate(self, request):
        result = super().authenticate(request)
        if result is not None:
            mark_seen(result[0])
        return result


def mark_seen(user):
    if not cache.add(f'seen:{user.pk}', 1, int(SEEN_EVERY.total_seconds())):
        return
    now = timezone.now()
    Profile.objects.filter(user=user).filter(
        Q(last_seen_at__isnull=True) | Q(last_seen_at__lt=now - SEEN_EVERY)
    ).update(last_seen_at=now)


try:  # OpenAPI: the same bearer scheme as simplejwt's own class
    from drf_spectacular.contrib.rest_framework_simplejwt import SimpleJWTScheme

    class TrackingJWTScheme(SimpleJWTScheme):
        target_class = 'accounts.authentication.TrackingJWTAuthentication'
except ImportError:  # pragma: no cover
    pass
