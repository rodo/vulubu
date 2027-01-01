"""Book providers: Open Library, then the BnF catalogue, then Google Books."""
# The BnF answers XML: the standard library parser, safe here since expat 2.4 (no entity
# expansion bomb) and it never fetches external entities.
import re
import xml.etree.ElementTree as ET  # noqa: N817

from django.conf import settings

from ..book_kind import guess_book_kind
from ..normalize import clean_isbn, isbn13_to_10, is_valid_isbn13, to_isbn13
from .base import Candidate, Provider, clip, language_code, names, positive, strip_html, year_of
from .http import NOT_FOUND, ProviderError, cache_read, cache_write, get_text

OL_FIELDS = ','.join([
    'key', 'title', 'subtitle', 'author_name', 'first_publish_year', 'cover_i',
    'publisher', 'number_of_pages_median', 'edition_key', 'subject', 'series_name',
    # The best edition of each work (Open Library ranks editions in `lang` first): its ISBN.
    'editions', 'editions.key', 'editions.isbn', 'editions.language',
])


def edition_isbn13(doc: dict) -> str | None:
    """The ISBN-13 of the work's best edition (in the search language when there is one)."""
    editions = (doc.get('editions') or {}).get('docs') or []
    for edition in editions:
        # An ISBN-13 as printed wins over one converted from an ISBN-10.
        isbns = sorted(edition.get('isbn', []), key=lambda isbn: len(clean_isbn(isbn)) != 13)
        found = next(filter(None, map(to_isbn13, isbns)), None)
        if found:
            return found
    return None


class OpenLibraryProvider(Provider):
    name = key = 'openlibrary'
    work_type = 'book'

    def _search(self, query_key: str, params: dict, isbn13: str | None = None,
                language: str = 'fr') -> list[Candidate]:
        lang = language_code(language) or 'fr'
        params = {**params, 'fields': OL_FIELDS, 'limit': settings.CATALOG_LOOKUP_MAX_RESULTS, 'lang': lang}
        payload = self.fetch(f'{query_key}|lang:{lang}', '/search.json', params) or {}
        return [c for c in (self._candidate(doc, isbn13) for doc in payload.get('docs', [])) if c]

    def search(self, query, author=None, language='fr'):
        params = {'title': query}
        key = f'q:{query.lower()}'
        if author:
            params['author'] = author
            key += f'|author:{author.lower()}'
        return self._search(key, params, language=language)

    def search_isbn(self, isbn13, language='fr'):
        return self._search(f'isbn:{isbn13}', {'q': f'isbn:{isbn13}'}, isbn13, language)

    def details(self, external_id, language='fr'):
        # external_id: the Open Library work id ("OL45804W"), or "isbn:<13 digits>"
        if external_id.startswith('isbn:'):
            results = self.search_isbn(external_id[5:], language)
        else:
            results = self._search(f'key:{external_id}', {'q': f'key:/works/{external_id}'}, language=language)
        return results[0] if results else None

    def _candidate(self, doc: dict, isbn13: str | None) -> Candidate | None:
        title = clip(doc.get('title'), 500)
        work_key = (doc.get('key') or '').rsplit('/', 1)[-1]
        if not title or not work_key:
            return None
        if doc.get('subtitle'):
            title = clip(f"{title} : {doc['subtitle']}", 500)
        covers = self.covers_url()
        if isbn13:
            artwork = f'{covers}/b/isbn/{isbn13}-L.jpg?default=false'
        elif doc.get('cover_i'):
            artwork = f"{covers}/b/id/{doc['cover_i']}-L.jpg?default=false"
        else:
            artwork = None
        # Searched by ISBN: that edition. Else the best edition's ISBN, so the work
        # has one (bookshop links, issue #42); the external id stays the work.
        found = isbn13 or edition_isbn13(doc)
        publishers = names(doc.get('publisher', []), 1)
        # A story series as often as a publisher's collection (issue #39, decision 30).
        series = names(doc.get('series_name', []), 1)
        return Candidate(
            type='book', source=self.name,
            external_id=f'isbn:{isbn13}' if isbn13 else work_key,
            title=title, year=year_of(doc.get('first_publish_year')),
            details={
                'isbn13': found,
                'isbn10': isbn13_to_10(found) if found else None,
                'authors': names(doc.get('author_name', []), 10),
                'publisher': clip(publishers[0], 200) if publishers else None,
                'collection': clip(series[0], 200) if series else None,
                'page_count': positive(doc.get('number_of_pages_median')),
                'kind': guess_book_kind(doc.get('subject')),
                'openlibrary_id': work_key,
            },
            artwork_url=artwork,
        )

    def covers_url(self) -> str:
        return settings.CATALOG_PROVIDER_URLS['openlibrary_covers']

    def artwork_url(self, work, language='fr'):
        details = work.details
        if details and details.isbn13:
            return f'{self.covers_url()}/b/isbn/{details.isbn13}-L.jpg?default=false'
        if details and details.openlibrary_id:
            candidate = self.details(details.openlibrary_id, language)
            return candidate.artwork_url if candidate else None
        return None


GB_IMAGE_SIZES = ['extraLarge', 'large', 'medium', 'small', 'thumbnail', 'smallThumbnail']


class GoogleBooksProvider(Provider):
    name = key = 'googlebooks'
    work_type = 'book'
    key_setting = 'GOOGLE_BOOKS_API_KEY'

    def _params(self, **params):
        return {**params, 'key': settings.GOOGLE_BOOKS_API_KEY}

    def _search(self, query_key: str, q: str, isbn13: str | None = None) -> list[Candidate]:
        params = self._params(q=q, printType='books', maxResults=settings.CATALOG_LOOKUP_MAX_RESULTS)
        payload = self.fetch(query_key, '/volumes', params) or {}
        return [c for c in (self._candidate(item, isbn13) for item in payload.get('items', [])) if c]

    def search(self, query, author=None, language='fr'):
        q = f'intitle:{query}' + (f' inauthor:{author}' if author else '')
        return self._search(f'q:{q.lower()}', q)

    def search_isbn(self, isbn13, language='fr'):
        return self._search(f'isbn:{isbn13}', f'isbn:{isbn13}', isbn13)

    def details(self, external_id, language='fr'):
        payload = self.fetch(f'id:{external_id}', f'/volumes/{external_id}', self._params())
        return self._candidate(payload) if payload else None

    def _candidate(self, item: dict, isbn13: str | None = None) -> Candidate | None:
        info = item.get('volumeInfo') or {}
        title = clip(info.get('title'), 500)
        if not title or not item.get('id'):
            return None
        if info.get('subtitle'):
            title = clip(f"{title} : {info['subtitle']}", 500)
        identifiers = {i.get('type'): i.get('identifier') for i in info.get('industryIdentifiers', [])}
        found = to_isbn13(identifiers.get('ISBN_13') or identifiers.get('ISBN_10') or '')
        isbn = isbn13 or (found if found and is_valid_isbn13(found) else None)
        images = info.get('imageLinks') or {}
        artwork = next((images[size] for size in GB_IMAGE_SIZES if images.get(size)), None)
        if artwork:
            artwork = artwork.replace('http://', 'https://', 1).replace('&edge=curl', '')
        return Candidate(
            type='book', source=self.name, external_id=item['id'],
            title=title, year=year_of(info.get('publishedDate')),
            original_language=language_code(info.get('language')),
            genres=names(info.get('categories', []), 5),
            synopsis=clip(strip_html(info.get('description')), 2000),
            details={
                'isbn13': isbn,
                'isbn10': isbn13_to_10(isbn) if isbn else None,
                'authors': names(info.get('authors', []), 10),
                'publisher': clip(info.get('publisher'), 200) or None,
                'page_count': positive(info.get('pageCount')),
                'kind': guess_book_kind(info.get('categories')),
                'googlebooks_id': item['id'],
            },
            artwork_url=artwork,
        )

    def artwork_url(self, work, language='fr'):
        details = work.details
        if details and details.googlebooks_id:
            candidate = self.details(details.googlebooks_id, language)
        elif details and details.isbn13:
            results = self.search_isbn(details.isbn13, language)
            candidate = results[0] if results else None
        else:
            candidate = None
        return candidate.artwork_url if candidate else None


# ── BnF catalogue (issue #88) ──────────────────────────────────────

SRU_NS = {'srw': 'http://www.loc.gov/zing/srw/', 'mxc': 'info:lc/xmlns/marcxchange-v2',
          'sd': 'http://www.loc.gov/zing/srw/diagnostic/'}
# UNIMARC 105 $a, position 11: the literary form of a text (issue #24).
UNIMARC_LITERARY_FORMS = {'a': 'novel', 'b': 'theatre', 'c': 'essay', 'e': 'diary_letters',
                          'f': 'short_stories', 'g': 'poetry'}
# Relator codes ($4): author, translator.
AUTHOR_CODES, TRANSLATOR_CODES = {'070'}, {'730'}
# Non-sorting markers of UNIMARC titles ("L'" before the sort key…).
_NON_SORTING = dict.fromkeys(map(ord, '\x88\x89\x98\x9c'))


def _sru_term(value: str) -> str:
    """A search term inside the double quotes of a CQL query."""
    return re.sub(r'["\\]', ' ', value).strip()


def _subfields(field) -> list[tuple[str, str]]:
    return [(sub.get('code'), (sub.text or '').translate(_NON_SORTING).strip())
            for sub in field.findall('mxc:subfield', SRU_NS)]


def _first(fields: dict, tag: str, code: str) -> str | None:
    for field in fields.get(tag, []):
        for sub_code, value in field:
            if sub_code == code and value:
                return value
    return None


def bnf_record(record) -> dict | None:
    """The fields vulubu keeps from a UNIMARC record of a printed book; None for anything else
    (sound recording, score, periodical…)."""
    leader = (record.findtext('mxc:leader', default='', namespaces=SRU_NS) or '').ljust(8)
    if leader[6] != 'a' or leader[7] != 'm':
        return None
    fields: dict[str, list] = {}
    for field in record.findall('mxc:datafield', SRU_NS):
        fields.setdefault(field.get('tag'), []).append(_subfields(field))
    authors, translators, others = [], [], []
    for tag in ('700', '701', '702'):
        for field in fields.get(tag, []):
            values = dict(field)
            name = ' '.join(filter(None, [values.get('b'), values.get('a')]))
            codes = {value for code, value in field if code == '4'}
            if not name:
                continue
            if codes & TRANSLATOR_CODES:
                translators.append(name)
            elif codes & AUTHOR_CODES or (tag != '702' and not codes):
                authors.append(name)
            elif not codes:
                others.append(name)
    # A reissue often names its author only as a secondary responsibility, without role.
    authors = authors or others
    dated = _first(fields, '100', 'a') or ''
    form = (_first(fields, '105', 'a') or '').ljust(12)[11]
    pages = re.search(r'(\d+)\s*(?:p\b|p\.|pages)', _first(fields, '215', 'a') or '')
    return {
        'ark': record.get('id'),
        'title': _first(fields, '200', 'a'),
        'subtitle': _first(fields, '200', 'e'),
        'authors': authors,
        'translators': translators,
        'publisher': _first(fields, '214', 'c') or _first(fields, '210', 'c'),
        'collection': _first(fields, '225', 'a'),
        'year': dated[9:13] if dated[9:13].isdigit() else (_first(fields, '214', 'd') or _first(fields, '210', 'd')),
        'pages': int(pages.group(1)) if pages else None,
        'isbn': _first(fields, '010', 'a'),
        'kind': UNIMARC_LITERARY_FORMS.get(form),
    }


def parse_sru(text: str) -> dict:
    """The printed books of an SRU answer, as `{"records": [...]}` (what the cache keeps)."""
    try:
        root = ET.fromstring(text)
    except ET.ParseError as exc:
        raise ProviderError(f'invalid XML from the BnF: {exc}') from exc
    message = root.findtext('.//sd:message', namespaces=SRU_NS)
    if message:
        raise ProviderError(f'BnF SRU diagnostic: {message}')
    if root.find('srw:numberOfRecords', SRU_NS) is None:
        raise ProviderError('unexpected XML from the BnF')
    records = [bnf_record(r) for r in root.iterfind('.//srw:recordData/mxc:record', SRU_NS)]
    return {'records': [r for r in records if r]}


class BnfProvider(Provider):
    """The BnF catalogue through its SRU API (no key): legal deposit, so nearly every book
    published in France, recent `979-10` ISBNs included. Data under the Licence Ouverte (Etalab).
    Its catalogue also shows publishers' covers by ark (issue #174): first for a book created
    from the BnF, last for the others (its ark is then found by ISBN)."""

    name = key = 'bnf'
    work_type = 'book'

    def fetch(self, query_key: str, path: str, params: dict | None = None, headers: dict | None = None):
        payload = cache_read(self.work_type, self.name, query_key)
        if payload is None:
            text = get_text(self.base_url + path, params)
            payload = NOT_FOUND if text == NOT_FOUND else parse_sru(text)
            cache_write(self.work_type, self.name, query_key, payload)
        return None if payload == NOT_FOUND else payload

    def _search(self, query_key: str, cql: str, isbn13: str | None = None) -> list[Candidate]:
        params = {'version': '1.2', 'operation': 'searchRetrieve', 'recordSchema': 'unimarcXchange',
                  'maximumRecords': settings.CATALOG_LOOKUP_MAX_RESULTS,
                  'query': f'{cql} and bib.doctype any "a"'}
        payload = self.fetch(query_key, '/SRU', params) or {}
        return [c for c in (self._candidate(r, isbn13) for r in payload.get('records', [])) if c]

    def search(self, query, author=None, language='fr'):
        cql = f'bib.title all "{_sru_term(query)}"'
        key = f'q:{query.lower()}'
        if author:
            cql += f' and bib.author all "{_sru_term(author)}"'
            key += f'|author:{author.lower()}'
        return self._search(key, cql)

    def search_isbn(self, isbn13, language='fr'):
        # Older books are catalogued with their ISBN-10 only: both forms.
        terms = ' '.join(filter(None, [isbn13, isbn13_to_10(isbn13)]))
        return self._search(f'isbn:{isbn13}', f'bib.isbn any "{terms}"', isbn13)

    def details(self, external_id, language='fr'):
        # external_id: the ark of the record ("ark:/12148/cb35224436w").
        results = self._search(f'ark:{external_id}', f'bib.persistentid any "{_sru_term(external_id)}"')
        return results[0] if results else None

    def cover_url(self, ark: str) -> str:
        # A missing cover is a 500 HTML page (ARTWORK_HTML_ERROR_HOSTS), never a placeholder.
        return f"{settings.CATALOG_PROVIDER_URLS['bnf_covers']}/couverture?appName=NE&idArk={ark}&couverture=1"

    def artwork_url(self, work, language='fr'):
        details = work.details
        return self.cover_url(details.bnf_id) if details and getattr(details, 'bnf_id', None) else None

    def fallback_artwork_url(self, work, language='fr'):
        details = work.details
        if not details or getattr(details, 'bnf_id', None) or not getattr(details, 'isbn13', None):
            return None
        results = self.search_isbn(details.isbn13, language)
        return self.cover_url(results[0].external_id) if results else None

    def _candidate(self, record: dict, isbn13: str | None = None) -> Candidate | None:
        title = clip(record.get('title'), 500)
        ark = record.get('ark') or ''
        if not title or not re.fullmatch(r'ark:/12148/[a-z0-9]+', ark):
            return None
        if record.get('subtitle'):
            title = clip(f"{title} : {record['subtitle']}", 500)
        found = isbn13 or to_isbn13(record.get('isbn') or '')
        return Candidate(
            type='book', source=self.name, external_id=ark,
            title=title, year=year_of(record.get('year')),
            details={
                'isbn13': found,
                'isbn10': isbn13_to_10(found) if found else None,
                'authors': names(record.get('authors', []), 10),
                'translators': names(record.get('translators', []), 10),
                'publisher': clip(record.get('publisher'), 200) or None,
                'collection': clip(record.get('collection'), 200) or None,
                'page_count': positive(record.get('pages')),
                'kind': record.get('kind'),
                'bnf_id': ark,
            },
            # The BnF cover; Open Library's cover by ISBN comes next through the chain.
            artwork_url=self.cover_url(ark),
        )
