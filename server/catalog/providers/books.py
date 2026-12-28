"""Book providers: Open Library, then Google Books."""
from django.conf import settings

from ..book_kind import guess_book_kind
from ..normalize import clean_isbn, isbn13_to_10, is_valid_isbn13, to_isbn13
from .base import Candidate, Provider, clip, language_code, names, positive, strip_html, year_of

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
