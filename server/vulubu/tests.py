import re
from pathlib import Path

from django.test import TestCase
from django.urls import reverse

from . import android_version

REPO_ROOT = Path(__file__).resolve().parent.parent.parent


class HealthTests(TestCase):
    def test_health_needs_no_authentication(self):
        response = self.client.get(reverse('v1:health'))
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json(), {'status': 'ok'})


class AppVersionTests(TestCase):
    def test_app_version_returns_the_latest_published_build(self):
        response = self.client.get(reverse('v1:app-version'))
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json(), {
            'latest_build': android_version.ANDROID_LATEST_BUILD,
            'latest_version': android_version.ANDROID_LATEST_VERSION,
        })


class AndroidVersionAlignmentTests(TestCase):
    """android/app/version.properties and android_version.py stay in sync."""

    def test_versions_are_aligned(self):
        props_file = REPO_ROOT / 'android' / 'app' / 'version.properties'
        if not props_file.exists():
            self.skipTest('android/ is not part of this checkout')
        props = dict(
            line.split('=', 1)
            for line in props_file.read_text().splitlines()
            if re.match(r'^(major|minor|patch|build)=', line)
        )
        self.assertEqual(int(props['build']), android_version.ANDROID_LATEST_BUILD)
        self.assertEqual(
            f"{props['major']}.{props['minor']}.{props['patch']}".replace('\n', ''),
            android_version.ANDROID_LATEST_VERSION,
        )


class AuthenticationByDefaultTests(TestCase):
    def test_admin_requires_login(self):
        response = self.client.get('/admin/')
        self.assertEqual(response.status_code, 302)
