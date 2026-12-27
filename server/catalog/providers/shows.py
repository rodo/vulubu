"""DATAtourisme (issue #77, decision 33): the shows of the French tourism open data, searched
by a part of the title and a town (OEU-14). The key stays on the server (header `X-API-Key`).

The API gives the address and the coordinates of a show's place, but neither its name nor an
identifier: the app names the venue, helped by the closest known venue (OEU-17). Nor does it
give any credit (playwright, director, cast, opening act).
"""
import logging
import re
from datetime import date, datetime, time, timedelta

from django.conf import settings
from django.utils import timezone

from ..models import DEFAULT_TIMEZONE, LookupCache, ShowKind, Source, WorkType
from .base import Candidate, Provider, clip, strip_html
from .http import NOT_FOUND, ProviderUnavailable, cache_read, cache_write, get_json

logger = logging.getLogger(__name__)

# The show classes of the ontology. A play is often a `TheaterEvent` without `ShowEvent`.
SHOW_TYPES = ('ShowEvent', 'TheaterEvent', 'Concert')
KIND_BY_TYPE = {'TheaterEvent': ShowKind.THEATRE, 'Concert': ShowKind.CONCERT}
KIND_BY_THEME = {'Theatre': ShowKind.THEATRE, 'Humour': ShowKind.COMEDY}
FIELDS = 'uuid,label,type,hasTheme,hasDescription,takesPlaceAt,isLocatedAt,hasContact,hasBeenCreatedBy'
MAX_RESULTS = 20
MAX_PERFORMANCES = 50
SYNOPSIS_MAX = 2000
# A 429 without Retry-After pauses the whole server this long (quota: 1,000 requests an hour).
DEFAULT_PAUSE = 3600
PAUSE_KEY = '!paused'


def _quoted(value: str) -> str:
    # A filter value is quoted: quotes and the AND/OR syntax inside it are dropped.
    return '"%s"' % re.sub(r'["\\]', ' ', value).strip()


def _localized(value, language: str) -> str:
    """A `{"@fr": …, "@en": …}` text in the user's language, else French, else any."""
    if isinstance(value, str):
        return value
    if not isinstance(value, dict) or not value:
        return ''
    for key in (f'@{language}', '@fr'):
        if value.get(key):
            return str(value[key])
    return str(next(iter(value.values())) or '')


def _date(value) -> date | None:
    try:
        return date.fromisoformat(str(value)[:10])
    except (TypeError, ValueError):
        return None


def _time(value) -> time | None:
    match = re.match(r'^(\d{1,2}):(\d{2})', str(value or ''))
    if not match:
        return None
    hours, minutes = int(match.group(1)), int(match.group(2))
    return time(hours, minutes) if hours < 24 and minutes < 60 else None


def _float(value) -> float | None:
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


class DatatourismeProvider(Provider):
    name = Source.DATATOURISME
    key = 'datatourisme'
    work_type = WorkType.SHOW
    key_setting = 'DATATOURISME_API_KEY'

    @property
    def base_url(self) -> str:
        return settings.DATATOURISME_API_BASE_URL.rstrip('/')

    # ── HTTP, behind the 24-hour cache and the server-wide pause ───

    def _paused_until(self) -> datetime | None:
        entry = LookupCache.objects.filter(work_type=self.work_type, provider=self.name, query_key=PAUSE_KEY).first()
        if entry is None:
            return None
        until = datetime.fromisoformat(entry.payload['until'])
        return until if until > timezone.now() else None

    def _pause(self, seconds: int | None) -> None:
        until = timezone.now() + timedelta(seconds=seconds or DEFAULT_PAUSE)
        cache_write(self.work_type, self.name, PAUSE_KEY, {'until': until.isoformat()})
        logger.warning('DATAtourisme quota reached: paused until %s', until.isoformat())

    def fetch(self, query_key: str, path: str, params: dict | None = None, headers: dict | None = None):
        payload = cache_read(self.work_type, self.name, query_key)
        if payload is not None:
            return None if payload == NOT_FOUND else payload
        if self._paused_until():
            raise ProviderUnavailable('DATAtourisme paused after a 429')
        try:
            payload = get_json(self.base_url + path, params=params,
                               headers={'X-API-Key': settings.DATATOURISME_API_KEY})
        except ProviderUnavailable as exc:
            if exc.status == 429:
                self._pause(exc.retry_after)
            raise
        cache_write(self.work_type, self.name, query_key, payload)
        return None if payload == NOT_FOUND else payload

    # ── Search (OEU-14) and one record ─────────────────────────────

    def search_show(self, query: str, city: str, language: str = 'fr') -> list[Candidate]:
        filters = ' AND '.join([
            f'label[text]={_quoted(query)}',
            f'isLocatedAt.address.addressLocality[text]={_quoted(city)}',
            f'type[in]={",".join(SHOW_TYPES)}',
        ])
        params = {'filters': filters, 'fields': FIELDS, 'page_size': MAX_RESULTS, 'lang': language}
        key = f'search:{language}:{query.strip().lower()}|{city.strip().lower()}'
        payload = self.fetch(key, '/entertainmentAndEvent', params) or {}
        candidates = []
        for record in payload.get('objects') or []:
            candidate = self.candidate(record, language)
            if candidate is not None:
                # The record is kept on its own as well: creating the show reads it again.
                cache_write(self.work_type, self.name, f'record:{candidate.external_id}', record)
                candidates.append(candidate)
        return candidates

    def search(self, query: str, author: str | None = None, language: str = 'fr') -> list[Candidate]:
        return []  # a show is searched with its town: see search_show

    def details(self, external_id: str, language: str = 'fr') -> Candidate | None:
        record = self.record(external_id)
        return None if record is None else self.candidate(record, language)

    def record(self, uuid: str) -> dict | None:
        """The raw record of an event, from the cache of the search if it is there."""
        return self.fetch(f'record:{uuid}', f'/catalog/{uuid}', {'fields': FIELDS})

    # ── Mapping (OEU-14, rule 3) ───────────────────────────────────

    def candidate(self, record: dict, language: str) -> Candidate | None:
        uuid = record.get('uuid')
        types = set(record.get('type') or [])
        title = clip(_localized(record.get('label'), language), 500)
        if not uuid or not title or not types & set(SHOW_TYPES):
            return None
        producer = (record.get('hasBeenCreatedBy') or {}).get('legalName')
        candidate = Candidate(
            type=WorkType.SHOW, source=self.name, external_id=str(uuid), title=title,
            synopsis=self.synopsis(record, language),
            details={'kind': self.kind(record, types), 'website': self.website(record),
                     'datatourisme_uuid': str(uuid), 'datatourisme_producer': clip(producer, 200) or None},
        )
        candidate.performances = self.performances(record)
        candidate.contact_name = self.contact_name(record)
        return candidate

    @staticmethod
    def kind(record: dict, types: set) -> str | None:
        for name, kind in KIND_BY_TYPE.items():
            if name in types:
                return kind
        for theme in record.get('hasTheme') or []:
            kind = KIND_BY_THEME.get((theme or {}).get('key'))
            if kind:
                return kind
        return None

    @staticmethod
    def synopsis(record: dict, language: str) -> str:
        for description in record.get('hasDescription') or []:
            for name in ('shortDescription', 'description'):
                text = strip_html(_localized((description or {}).get(name), language))
                if text:
                    return text[:SYNOPSIS_MAX]
        return ''

    @staticmethod
    def place(record: dict) -> dict | None:
        """The first place of the event: address, INSEE code, coordinates; no name."""
        for located in record.get('isLocatedAt') or []:
            located = located or {}
            address = next(iter(located.get('address') or []), None) or {}
            city = address.get('hasAddressCity') or {}
            geo = located.get('geo') or {}
            latitude, longitude = _float(geo.get('latitude')), _float(geo.get('longitude'))
            if latitude is None or longitude is None:
                latitude = longitude = None
            insee = str(city.get('insee') or '') or None
            postal_code = str(address.get('postalCode') or '').strip().upper() or None
            return {
                'street_address': clip(', '.join(address.get('streetAddress') or []), 300) or None,
                'postal_code': postal_code if postal_code and re.fullmatch(
                    r'[0-9A-Z][0-9A-Z -]{1,8}[0-9A-Z]', postal_code) else None,
                'city': clip(address.get('addressLocality') or _localized(city.get('label'), 'fr'), 200) or None,
                'insee': insee if insee and re.fullmatch(r'([0-9]{2}|2A|2B)[0-9]{3}', insee) else None,
                'country': 'FR',
                'latitude': latitude,
                'longitude': longitude,
            }
        return None

    def performances(self, record: dict) -> list[dict]:
        """One performance per `takesPlaceAt`, the closest to today first, 50 at most."""
        place = self.place(record)
        today = timezone.localdate()
        rows, seen = [], set()
        for period in record.get('takesPlaceAt') or []:
            period = period or {}
            starts_on = _date(period.get('startDate'))
            starts_at = _time(period.get('startTime')) if starts_on else None
            ends_at = _time(period.get('endTime')) if starts_at else None
            key = (starts_on, starts_at)
            if key in seen:
                continue
            seen.add(key)
            rows.append({'starts_on': starts_on, 'starts_at': starts_at, 'ends_at': ends_at,
                         'timezone': DEFAULT_TIMEZONE, 'place': place})
        rows.sort(key=lambda row: (row['starts_on'] is None,
                                   abs((row['starts_on'] - today).days) if row['starts_on'] else 0,
                                   row['starts_on'] or today, row['starts_at'] or time.min))
        return rows[:MAX_PERFORMANCES]

    @staticmethod
    def website(record: dict) -> str | None:
        """The event's page (organiser, agenda, ticketing): the first https homepage."""
        for contact in record.get('hasContact') or []:
            for url in (contact or {}).get('homepage') or []:
                url = str(url or '').strip()
                if url.startswith('https://') and len(url) <= 500:
                    return url
        return None

    @staticmethod
    def contact_name(record: dict) -> str | None:
        """The name of the event's contact, often the venue's: a hint to name the venue (OEU-17)."""
        for contact in record.get('hasContact') or []:
            name = (contact or {}).get('legalName')
            if name:
                return clip(name, 200)
        return None
