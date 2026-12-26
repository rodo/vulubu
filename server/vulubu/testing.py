"""Test helpers: in-memory task queue, isolated media, clean throttles."""
import io
import random
import shutil
import tempfile

from django.core.cache import cache
from django.test import TestCase, override_settings
from PIL import Image
from procrastinate import testing
from procrastinate.contrib.django import procrastinate_app
from rest_framework.test import APIClient
from rest_framework.throttling import SimpleRateThrottle

# Throttles stay active in tests, with rates no test reaches by accident.
TEST_THROTTLE_RATES = {'auth': '1000/min', 'lookup': '1000/min'}


class VulubuTestCase(TestCase):
    """Every test gets an in-memory procrastinate connector and its own MEDIA_ROOT."""

    client_class = APIClient

    def setUp(self):
        super().setUp()
        cache.clear()  # throttle counters
        self.set_throttle_rates(TEST_THROTTLE_RATES)
        media = tempfile.mkdtemp(prefix='vulubu-media-')
        self.addCleanup(shutil.rmtree, media, ignore_errors=True)
        media_override = override_settings(MEDIA_ROOT=media)
        media_override.enable()
        self.addCleanup(media_override.disable)
        replace = procrastinate_app.current_app.replace_connector(testing.InMemoryConnector())
        self.procrastinate = replace.__enter__()
        self.addCleanup(replace.__exit__, None, None, None)

    def set_throttle_rates(self, rates):
        # SimpleRateThrottle reads the rates once, at import: patch the class.
        previous = SimpleRateThrottle.THROTTLE_RATES
        SimpleRateThrottle.THROTTLE_RATES = rates
        self.addCleanup(setattr, SimpleRateThrottle, 'THROTTLE_RATES', previous)

    @property
    def jobs(self):
        return list(self.procrastinate.connector.jobs.values())

    def jobs_of(self, task_name):
        return [job for job in self.jobs if job['task_name'].endswith(task_name)]


def make_user(email='lea@example.org', password='Une-phrase-longue-42', pseudo=None, verified=True, **extra):
    from django.utils import timezone

    from accounts.models import Profile, User

    user = User.objects.create_user(email, password, **extra)
    if verified:
        user.email_verified_at = timezone.now()
        user.save(update_fields=['email_verified_at'])
    Profile.objects.create(user=user, pseudo=pseudo or email.split('@')[0])
    return user


def image_bytes(width=400, height=600, fmt='JPEG', noise=True) -> bytes:
    """A real image; noise keeps it well above ARTWORK_MIN_BYTES once compressed."""
    image = Image.new('RGB', (width, height), (180, 40, 60))
    if noise:
        rng = random.Random(width * 7919 + height)
        pixels = image.load()
        for _ in range(width * height // 4):
            pixels[rng.randrange(width), rng.randrange(height)] = (
                rng.randrange(256), rng.randrange(256), rng.randrange(256),
            )
    out = io.BytesIO()
    image.save(out, format=fmt)
    return out.getvalue()
