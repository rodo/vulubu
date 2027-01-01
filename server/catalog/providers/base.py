"""Common interface of the catalogue providers (specifications.md § 8)."""
import re
from dataclasses import asdict, dataclass, field
from html import unescape

from django.conf import settings

from .http import NOT_FOUND, cached_get_json

# Person fields of each type's details: authors, directors, creators.
PEOPLE_FIELD = {'book': 'authors', 'film': 'directors', 'series': 'creators', 'video': 'channel'}
# A show's persons: the first of these fields that is filled (a concert's artists,
# a play's playwrights…), then its company.
SHOW_PEOPLE_ORDER = ('performers', 'playwrights', 'directors', 'cast_members')


def people_of(details, work_type: str) -> list[str]:
    """The persons of a details row or dict: a list, or a video's channel (a single string)."""
    def get(name):
        return details.get(name) if isinstance(details, dict) else getattr(details, name, None)

    if work_type == 'show':
        for name in SHOW_PEOPLE_ORDER:
            if get(name):
                return list(get(name))
        return [get('company')] if get('company') else []
    value = get(PEOPLE_FIELD[work_type])
    if isinstance(value, str):
        return [value] if value else []
    return list(value or [])
TMDB_LANGUAGES = {'fr': 'fr-FR', 'en': 'en-US'}


@dataclass
class Candidate:
    """A work found at a provider, before it enters the catalogue."""

    type: str
    source: str
    external_id: str
    title: str
    original_title: str | None = None
    year: int | None = None
    original_language: str | None = None
    genres: list[str] = field(default_factory=list)
    synopsis: str = ''
    details: dict = field(default_factory=dict)
    artwork_url: str | None = None
    # A show (issue #77): its performances, each with its place, and a hint to name the venue.
    performances: list = field(default_factory=list)
    contact_name: str | None = None

    @property
    def people(self) -> list[str]:
        return people_of(self.details, self.type)

    def as_dict(self) -> dict:
        return asdict(self)


class Provider:
    """One source of metadata and artwork for one work type."""

    name: str = ''          # value of catalog_work.source
    key: str = ''           # entry of CATALOG_PROVIDERS
    work_type: str = ''
    key_setting: str | None = None  # setting holding the API key, if any

    def is_configured(self) -> bool:
        return not self.key_setting or bool(getattr(settings, self.key_setting, ''))

    @property
    def base_url(self) -> str:
        return settings.CATALOG_PROVIDER_URLS[self.name]

    def fetch(self, query_key: str, path: str, params: dict | None = None, headers: dict | None = None):
        """Cached GET; return None for a 404."""
        payload = cached_get_json(self.work_type, self.name, query_key, self.base_url + path, params, headers)
        return None if payload == NOT_FOUND else payload

    def search(self, query: str, author: str | None = None, language: str = 'fr') -> list[Candidate]:
        raise NotImplementedError

    def search_isbn(self, isbn13: str, language: str = 'fr') -> list[Candidate]:
        return []

    def details(self, external_id: str, language: str = 'fr') -> Candidate | None:
        raise NotImplementedError

    def artwork_url(self, work, language: str = 'fr') -> str | None:
        """URL of the artwork of a catalogue work, from its stored identifiers."""
        return None

    def fallback_artwork_url(self, work, language: str = 'fr') -> str | None:
        """URL found at a higher cost (one more call): tried after every provider's `artwork_url`."""
        return None


# ── Small parsing helpers shared by the providers ──────────────────

def year_of(value) -> int | None:
    match = re.match(r'^\s*(\d{4})', str(value or ''))
    if not match:
        return None
    year = int(match.group(1))
    return year if 1000 <= year <= 2100 else None


def clip(value, limit: int) -> str:
    return (value or '').strip()[:limit]


def strip_html(value: str | None) -> str:
    return unescape(re.sub(r'<[^>]+>', '', value or '')).strip()


def language_code(value) -> str | None:
    value = (value or '').strip().lower()
    return value if re.fullmatch(r'[a-z]{2,3}', value) else None


def positive(value) -> int | None:
    try:
        number = int(value)
    except (TypeError, ValueError):
        return None
    return number if number > 0 else None


def names(items, limit: int | None = None) -> list[str]:
    result = [str(name).strip() for name in items if name and str(name).strip()]
    return result[:limit] if limit else result


def split_names(value: str | None, limit: int | None = None) -> list[str]:
    """OMDb lists people as "A, B, C"; "N/A" means none."""
    if not value or value == 'N/A':
        return []
    return names(value.split(','), limit)
