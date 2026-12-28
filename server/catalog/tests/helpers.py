"""Provider mocks: every HTTP call goes through `responses`, never to the network."""
import json
import re
from pathlib import Path

import responses
from django.conf import settings
from django.test import override_settings

FIXTURES = Path(__file__).parent / 'fixtures'

# Keys of the providers that need one: tests never use real keys.
with_keys = override_settings(
    GOOGLE_BOOKS_API_KEY='test-google-key', TMDB_API_TOKEN='test-tmdb-token', OMDB_API_KEY='test-omdb-key',
    YOUTUBE_API_KEY='test-youtube-key',
)
without_keys = override_settings(GOOGLE_BOOKS_API_KEY='', TMDB_API_TOKEN='', OMDB_API_KEY='', YOUTUBE_API_KEY='')


def fixture(name: str):
    return json.loads((FIXTURES / name).read_text())


def url(provider: str, path: str = '') -> str:
    return settings.CATALOG_PROVIDER_URLS[provider] + path


def url_re(provider: str, path: str = '') -> re.Pattern:
    """Match a provider URL whatever its query string."""
    return re.compile(re.escape(url(provider, path)) + r'(\?.*)?$')


class MockedProviders:
    """Mixin: `self.http` is an active `responses` mock; unexpected calls fail the test."""

    def setUp(self):
        super().setUp()
        self.http = responses.RequestsMock(assert_all_requests_are_fired=False)
        self.http.start()
        self.addCleanup(self.http.stop)
        self.addCleanup(self.http.reset)

    def mock_json(self, provider, path, name_or_payload, status=200, headers=None, method=responses.GET):
        payload = fixture(name_or_payload) if isinstance(name_or_payload, str) else name_or_payload
        return self.http.add(method, url_re(provider, path), json=payload, status=status, headers=headers)

    def mock_xml(self, provider, path, name_or_body, status=200):
        """An XML answer (the BnF's SRU, issue #88), from a fixture file or a string."""
        body = (FIXTURES / name_or_body).read_text() if name_or_body.endswith('.xml') else name_or_body
        return self.http.add(responses.GET, url_re(provider, path), body=body, status=status,
                             content_type='application/xml')

    def mock_status(self, provider, path, status, headers=None):
        return self.http.add(responses.GET, url_re(provider, path), status=status, headers=headers or {})

    def calls_to(self, provider, path=''):
        prefix = url(provider, path)
        return [call for call in self.http.calls if call.request.url.startswith(prefix)]
