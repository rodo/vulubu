"""Provider chains per work type, from CATALOG_PROVIDERS."""
from django.conf import settings

from .books import GoogleBooksProvider, OpenLibraryProvider
from .screen import OmdbProvider, TmdbMovieProvider, TmdbTvProvider, TvmazeProvider

PROVIDERS = {
    cls.key: cls for cls in [
        OpenLibraryProvider, GoogleBooksProvider, TmdbMovieProvider, OmdbProvider, TmdbTvProvider, TvmazeProvider,
    ]
}


def chain(work_type: str) -> list:
    """Configured providers of a type, main one first; those without key are skipped."""
    providers = [PROVIDERS[key]() for key in settings.CATALOG_PROVIDERS[work_type]]
    return [p for p in providers if p.is_configured()]


def by_source(work_type: str, source: str):
    """The provider of a type for a `catalog_work.source` value, configured or not."""
    for key in settings.CATALOG_PROVIDERS[work_type]:
        provider = PROVIDERS[key]()
        if provider.name == source:
            return provider
    return None
