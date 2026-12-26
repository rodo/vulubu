"""Film and series providers: TMDB, with OMDb (films) and TVmaze (series)."""
from django.conf import settings

from .base import (
    TMDB_LANGUAGES, Candidate, Provider, clip, language_code, names, positive, split_names, strip_html, year_of,
)

# Search results are enriched with the details of the first ones (OEU-6:
# year and director or creator). The details are cached 30 days, so only a
# new search pays for these calls.
ENRICHED_RESULTS = 5
TMDB_STATUS = {
    'Returning Series': 'ongoing', 'In Production': 'ongoing', 'Planned': 'ongoing', 'Pilot': 'ongoing',
    'Ended': 'ended', 'Canceled': 'canceled',
}
TVMAZE_STATUS = {'Running': 'ongoing', 'In Development': 'ongoing', 'To Be Determined': 'ongoing', 'Ended': 'ended'}


def _enrich(provider, ids: list[str], language: str) -> dict[str, Candidate]:
    found = {}
    for external_id in ids:
        candidate = provider.details(external_id, language)
        if candidate:
            found[external_id] = candidate
    return found


class TmdbProvider(Provider):
    name = 'tmdb'
    key_setting = 'TMDB_API_TOKEN'
    search_path = ''
    details_path = ''

    def _headers(self):
        return {'Authorization': f'Bearer {settings.TMDB_API_TOKEN}'}

    def _language(self, language):
        return TMDB_LANGUAGES.get(language, 'en-US')

    def search(self, query, author=None, language='fr'):
        lang = self._language(language)
        payload = self.fetch(
            f'q:{query.lower()}|lang:{lang}', self.search_path,
            {'query': query, 'language': lang, 'include_adult': 'false'}, self._headers(),
        ) or {}
        results = payload.get('results', [])[:settings.CATALOG_LOOKUP_MAX_RESULTS]
        ids = [str(r['id']) for r in results if r.get('id')]
        enriched = _enrich(self, ids[:ENRICHED_RESULTS], language)
        return [enriched.get(str(r.get('id'))) or self._candidate(r, lang) for r in results if r.get('id')]

    def details(self, external_id, language='fr'):
        lang = self._language(language)
        payload = self.fetch(
            f'id:{external_id}|lang:{lang}', f'{self.details_path}/{external_id}',
            {'language': lang, 'append_to_response': 'credits,external_ids'}, self._headers(),
        )
        return self._candidate(payload, lang) if payload else None

    def poster(self, data: dict) -> str | None:
        path = data.get('poster_path')
        return settings.CATALOG_PROVIDER_URLS['tmdb_images'] + path if path else None

    def artwork_url(self, work, language='fr'):
        details = work.details
        if not details or not details.tmdb_id:
            return None
        candidate = self.details(str(details.tmdb_id), language)
        return candidate.artwork_url if candidate else None

    def _candidate(self, data: dict, lang: str) -> Candidate | None:
        raise NotImplementedError


def _cast(data: dict) -> list[str]:
    cast = sorted((data.get('credits') or {}).get('cast', []), key=lambda c: c.get('order', 999))
    return names((c.get('name') for c in cast), 5)


def _imdb(data: dict) -> str | None:
    value = data.get('imdb_id') or (data.get('external_ids') or {}).get('imdb_id')
    return value if value and str(value).startswith('tt') else None


class TmdbMovieProvider(TmdbProvider):
    key = 'tmdb_movie'
    work_type = 'film'
    search_path = '/search/movie'
    details_path = '/movie'

    def _candidate(self, data, lang):
        title = clip(data.get('title') or data.get('original_title'), 500)
        if not title or not data.get('id'):
            return None
        crew = (data.get('credits') or {}).get('crew', [])
        original = clip(data.get('original_title'), 500) or None
        return Candidate(
            type='film', source=self.name, external_id=str(data['id']),
            title=title, original_title=original if original != title else None,
            year=year_of(data.get('release_date')),
            original_language=language_code(data.get('original_language')),
            genres=names((g.get('name') for g in data.get('genres', [])), 5),
            synopsis=clip(data.get('overview'), 2000),
            details={
                'tmdb_id': data['id'],
                'imdb_id': _imdb(data),
                'directors': names((c.get('name') for c in crew if c.get('job') == 'Director'), 5),
                'cast_members': _cast(data),
                'countries': names((c.get('iso_3166_1') for c in data.get('production_countries', [])), 5),
                'runtime_minutes': positive(data.get('runtime')),
            },
            artwork_url=self.poster(data),
        )


class TmdbTvProvider(TmdbProvider):
    key = 'tmdb_tv'
    work_type = 'series'
    search_path = '/search/tv'
    details_path = '/tv'

    def _candidate(self, data, lang):
        title = clip(data.get('name') or data.get('original_name'), 500)
        if not title or not data.get('id'):
            return None
        first_year, last_year = year_of(data.get('first_air_date')), year_of(data.get('last_air_date'))
        runtimes = data.get('episode_run_time') or []
        networks = data.get('networks') or []
        original = clip(data.get('original_name'), 500) or None
        status = TMDB_STATUS.get(data.get('status'))
        return Candidate(
            type='series', source=self.name, external_id=str(data['id']),
            title=title, original_title=original if original != title else None,
            year=first_year,
            original_language=language_code(data.get('original_language')),
            genres=names((g.get('name') for g in data.get('genres', [])), 5),
            synopsis=clip(data.get('overview'), 2000),
            details={
                'tmdb_id': data['id'],
                'imdb_id': _imdb(data),
                'creators': names((c.get('name') for c in data.get('created_by', [])), 5),
                'cast_members': _cast(data),
                'network': clip(networks[0].get('name'), 200) if networks else None,
                'countries': names(data.get('origin_country', []), 5),
                'first_year': first_year,
                'last_year': last_year if status != 'ongoing' else None,
                'season_count': data.get('number_of_seasons'),
                'episode_count': data.get('number_of_episodes'),
                'episode_runtime_minutes': positive(runtimes[0]) if runtimes else None,
                'source_status': status,
            },
            artwork_url=self.poster(data),
        )


class OmdbProvider(Provider):
    name = 'omdb'
    key = 'omdb'
    work_type = 'film'
    key_setting = 'OMDB_API_KEY'

    def _get(self, query_key, **params):
        payload = self.fetch(query_key, '/', {**params, 'apikey': settings.OMDB_API_KEY}) or {}
        return payload if payload.get('Response') != 'False' else {}

    def search(self, query, author=None, language='fr'):
        payload = self._get(f'q:{query.lower()}', s=query, type='movie')
        results = payload.get('Search', [])[:settings.CATALOG_LOOKUP_MAX_RESULTS]
        ids = [r['imdbID'] for r in results if r.get('imdbID')]
        enriched = _enrich(self, ids[:ENRICHED_RESULTS], language)
        return [enriched.get(r.get('imdbID')) or self._candidate(r) for r in results if r.get('imdbID')]

    def details(self, external_id, language='fr'):
        payload = self._get(f'id:{external_id}', i=external_id, plot='short')
        return self._candidate(payload) if payload else None

    def _candidate(self, data: dict) -> Candidate | None:
        title, imdb = clip(data.get('Title'), 500), data.get('imdbID')
        if not title or not imdb:
            return None
        poster = data.get('Poster')
        plot = data.get('Plot')
        runtime = (data.get('Runtime') or '').split(' ')[0]
        return Candidate(
            type='film', source=self.name, external_id=imdb, title=title,
            year=year_of(data.get('Year')),
            genres=split_names(data.get('Genre'), 5),
            synopsis=clip(plot if plot and plot != 'N/A' else '', 2000),
            details={
                'imdb_id': imdb,
                'directors': split_names(data.get('Director'), 5),
                'cast_members': split_names(data.get('Actors'), 5),
                'runtime_minutes': positive(runtime),
            },
            artwork_url=poster if poster and poster.startswith('https://') else None,
        )

    def artwork_url(self, work, language='fr'):
        details = work.details
        if not details or not details.imdb_id:
            return None
        candidate = self.details(details.imdb_id, language)
        return candidate.artwork_url if candidate else None


class TvmazeProvider(Provider):
    name = 'tvmaze'
    key = 'tvmaze'
    work_type = 'series'

    def search(self, query, author=None, language='fr'):
        payload = self.fetch(f'q:{query.lower()}', '/search/shows', {'q': query}) or []
        shows = [item.get('show') or {} for item in payload][:settings.CATALOG_LOOKUP_MAX_RESULTS]
        return [c for c in (self._candidate(show) for show in shows) if c]

    def details(self, external_id, language='fr'):
        payload = self.fetch(
            f'id:{external_id}', f'/shows/{external_id}', {'embed[]': ['cast', 'seasons']},
        )
        return self._candidate(payload) if payload else None

    def _candidate(self, show: dict) -> Candidate | None:
        title = clip(show.get('name'), 500)
        if not title or not show.get('id'):
            return None
        embedded = show.get('_embedded') or {}
        seasons = embedded.get('seasons')
        channel = show.get('network') or show.get('webChannel') or {}
        country = (channel.get('country') or {}).get('code')
        status = TVMAZE_STATUS.get(show.get('status'))
        imdb = (show.get('externals') or {}).get('imdb')
        image = (show.get('image') or {}).get('original')
        return Candidate(
            type='series', source=self.name, external_id=str(show['id']), title=title,
            year=year_of(show.get('premiered')),
            genres=names(show.get('genres', []), 5),
            synopsis=clip(strip_html(show.get('summary')), 2000),
            details={
                'tvmaze_id': show['id'],
                'imdb_id': imdb if imdb and imdb.startswith('tt') else None,
                'cast_members': names(((c.get('person') or {}).get('name') for c in embedded.get('cast', [])), 5),
                'network': clip(channel.get('name'), 200) or None,
                'countries': [country] if country else [],
                'first_year': year_of(show.get('premiered')),
                'last_year': year_of(show.get('ended')),
                'season_count': len(seasons) if seasons is not None else None,
                'episode_count': sum(s.get('episodeOrder') or 0 for s in seasons) if seasons else None,
                'episode_runtime_minutes': positive(show.get('averageRuntime') or show.get('runtime')),
                'source_status': status,
            },
            artwork_url=image if image and image.startswith('https://') else None,
        )

    def artwork_url(self, work, language='fr'):
        details = work.details
        if not details or not details.tvmaze_id:
            return None
        candidate = self.details(str(details.tvmaze_id), language)
        return candidate.artwork_url if candidate else None
