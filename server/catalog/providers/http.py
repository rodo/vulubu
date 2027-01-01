"""HTTP access to the providers, with the 30-day lookup cache.

Errors are sorted the way the artwork task needs them (specifications.md
§ 3.4, rule 4): `ProviderUnavailable` (429, 5xx, timeout, network) is retried
later, `ProviderError` is a definitive failure, and a 404 is "no result".
"""
import logging
from datetime import timedelta
from email.utils import parsedate_to_datetime

import requests
from django.conf import settings
from django.db.models import Q
from django.utils import timezone

from ..models import LookupCache

logger = logging.getLogger(__name__)

NOT_FOUND = {'__status__': 404}


class ProviderError(Exception):
    """The provider answered something unusable. `status`: the HTTP status, if any."""

    def __init__(self, message, status=None):
        super().__init__(message)
        self.status = status


class ProviderUnavailable(ProviderError):
    """Temporary failure: retry later, after `retry_after` seconds if known."""

    def __init__(self, message, retry_after=None, status=None):
        super().__init__(message, status)
        self.retry_after = retry_after


def _retry_after(response) -> int | None:
    value = response.headers.get('Retry-After')
    if not value:
        return None
    if value.isdigit():
        return int(value)
    try:
        delay = (parsedate_to_datetime(value) - timezone.now()).total_seconds()
    except (TypeError, ValueError):
        return None
    return max(int(delay), 0)


def _session() -> requests.Session:
    session = requests.Session()
    session.headers['User-Agent'] = settings.CATALOG_USER_AGENT
    session.headers['Accept'] = 'application/json'
    return session


def get_text(url: str, params: dict | None = None, accept: str = 'application/xml'):
    """GET a text document (the BnF's XML); return NOT_FOUND on 404. Errors as `get_json`."""
    try:
        response = _session().get(url, params=params, headers={'Accept': accept},
                                  timeout=settings.CATALOG_HTTP_TIMEOUT)
    except (requests.Timeout, requests.ConnectionError) as exc:
        raise ProviderUnavailable(f'{type(exc).__name__} on {url}') from exc
    if response.status_code == 404:
        return NOT_FOUND
    if response.status_code == 429 or response.status_code >= 500:
        raise ProviderUnavailable(f'HTTP {response.status_code} on {url}', _retry_after(response),
                                  status=response.status_code)
    if response.status_code != 200:
        raise ProviderError(f'HTTP {response.status_code} on {_without_key(url)}', status=response.status_code)
    response.encoding = response.encoding or 'utf-8'
    return response.text


def _without_key(url: str) -> str:
    # A URL in an error message (and so in the logs) never carries an API key.
    return url.split('?')[0]


def get_json(url: str, params: dict | None = None, headers: dict | None = None):
    """GET a JSON document; return NOT_FOUND on 404."""
    try:
        response = _session().get(url, params=params, headers=headers, timeout=settings.CATALOG_HTTP_TIMEOUT)
    except (requests.Timeout, requests.ConnectionError) as exc:
        raise ProviderUnavailable(f'{type(exc).__name__} on {url}') from exc
    if response.status_code == 404:
        return NOT_FOUND
    if response.status_code == 429 or response.status_code >= 500:
        raise ProviderUnavailable(f'HTTP {response.status_code} on {url}', _retry_after(response),
                                  status=response.status_code)
    if response.status_code != 200:
        raise ProviderError(f'HTTP {response.status_code} on {_without_key(url)}', status=response.status_code)
    try:
        payload = response.json()
    except ValueError as exc:
        raise ProviderError(f'invalid JSON from {url}') from exc
    if not isinstance(payload, (dict, list)):
        raise ProviderError(f'unexpected JSON from {url}')
    return payload


def cache_ttl(provider: str, empty: bool = False) -> timedelta:
    """How long a provider's answers stay in the lookup cache: 30 days, 24 hours for an
    agenda such as DATAtourisme (specifications.md § 3.3, rule 4), and at most 24 hours for
    an answer without any result (issue #88)."""
    hours = settings.CATALOG_LOOKUP_CACHE_HOURS.get(provider)
    ttl = timedelta(hours=hours) if hours else timedelta(days=settings.CATALOG_LOOKUP_CACHE_DAYS)
    return min(ttl, timedelta(hours=settings.CATALOG_LOOKUP_EMPTY_CACHE_HOURS)) if empty else ttl


# The keys under which the providers list their results: Open Library, Google Books (and the
# YouTube API), TMDB, OMDb, the BnF records once read (issue #88).
RESULT_KEYS = ('docs', 'items', 'results', 'Search', 'records')


def is_empty(payload) -> bool:
    """An answer without any result: a 404, an empty list, or an empty list of results."""
    if payload == NOT_FOUND or payload == []:
        return True
    if not isinstance(payload, dict):
        return False
    if payload.get('Response') == 'False' or payload.get('totalItems') == 0:
        return True
    return any(key in payload and not payload[key] for key in RESULT_KEYS)


def _fresh(provider: str) -> Q:
    now = timezone.now()
    return (Q(empty=False, fetched_at__gte=now - cache_ttl(provider))
            | Q(empty=True, fetched_at__gte=now - cache_ttl(provider, empty=True)))


def cache_read(work_type: str, provider: str, query_key: str):
    """The fresh cached payload, or None."""
    entry = LookupCache.objects.filter(_fresh(provider), work_type=work_type, provider=provider,
                                       query_key=query_key).first()
    return None if entry is None else entry.payload


def cache_write(work_type: str, provider: str, query_key: str, payload) -> None:
    LookupCache.objects.update_or_create(
        work_type=work_type, provider=provider, query_key=query_key,
        defaults={'payload': payload, 'fetched_at': timezone.now(), 'empty': is_empty(payload)},
    )


def cached_get_json(work_type: str, provider: str, query_key: str, url: str,
                    params: dict | None = None, headers: dict | None = None):
    """`get_json` behind `catalog_lookup_cache` (docs/data-model.md § 5.4)."""
    payload = cache_read(work_type, provider, query_key)
    if payload is not None:
        return payload
    payload = get_json(url, params=params, headers=headers)
    cache_write(work_type, provider, query_key, payload)
    return payload


def purge_lookup_cache() -> int:
    """Every night: drop the cached answers past their lifetime (24 hours when empty)."""
    deleted = 0
    for provider in LookupCache.objects.values_list('provider', flat=True).distinct():
        count, _ = LookupCache.objects.filter(provider=provider).exclude(_fresh(provider)).delete()
        deleted += count
    return deleted


def download(url: str, max_bytes: int) -> bytes:
    """Download an image from an allowed host, following redirects by hand.

    Every hop is checked against ARTWORK_ALLOWED_HOSTS: the URLs come from
    provider answers and must not reach anything else (SSRF).
    """
    session = _session()
    session.headers['Accept'] = 'image/*'
    for _hop in range(5):
        check_artwork_url(url)
        try:
            response = session.get(url, timeout=settings.CATALOG_HTTP_TIMEOUT, stream=True, allow_redirects=False)
        except (requests.Timeout, requests.ConnectionError) as exc:
            raise ProviderUnavailable(f'{type(exc).__name__} on {url}') from exc
        with response:
            if response.is_redirect:
                url = requests.compat.urljoin(url, response.headers['Location'])
                continue
            if response.status_code == 404 or _html_error(url, response):
                return b''
            if response.status_code == 429 or response.status_code >= 500:
                raise ProviderUnavailable(f'HTTP {response.status_code} on {url}', _retry_after(response))
            if response.status_code != 200:
                raise ProviderError(f'HTTP {response.status_code} on {url}')
            length = response.headers.get('Content-Length')
            if length and length.isdigit() and int(length) > max_bytes:
                raise ProviderError(f'image too large ({length} bytes)')
            data = b''
            for chunk in response.iter_content(64 * 1024):
                data += chunk
                if len(data) > max_bytes:
                    raise ProviderError('image too large')
            return data
    raise ProviderError(f'too many redirects for {url}')


def _html_error(url: str, response) -> bool:
    """A 5xx HTML page from a host that answers so for a missing image (ARTWORK_HTML_ERROR_HOSTS)."""
    host = (requests.utils.urlparse(url).hostname or '').lower()
    return (response.status_code >= 500 and host in settings.ARTWORK_HTML_ERROR_HOSTS
            and response.headers.get('Content-Type', '').startswith('text/html'))


def check_artwork_url(url: str) -> None:
    parsed = requests.utils.urlparse(url)
    host = (parsed.hostname or '').lower()
    if parsed.scheme != 'https':
        raise ProviderError(f'refused artwork URL (not https): {url}')
    if not any(host == allowed or host.endswith('.' + allowed) for allowed in settings.ARTWORK_ALLOWED_HOSTS):
        raise ProviderError(f'refused artwork URL (host not allowed): {url}')
