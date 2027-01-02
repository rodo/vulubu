"""Settings shared by every environment.

`settings.py` (local, not committed) starts from `settings.dist.py`, which
imports this module and reads the machine-specific values from the
environment.
"""
from datetime import timedelta
from pathlib import Path

from django.utils.translation import gettext_lazy as _

BASE_DIR = Path(__file__).resolve().parent.parent

INSTALLED_APPS = [
    'django.contrib.admin',
    'django.contrib.auth',
    'django.contrib.contenttypes',
    'django.contrib.sessions',
    'django.contrib.messages',
    'django.contrib.staticfiles',
    'django.contrib.postgres',
    'rest_framework',
    'rest_framework_simplejwt.token_blacklist',
    'drf_spectacular',
    'corsheaders',
    'procrastinate.contrib.django',
    'accounts',
    'catalog',
    'entries',
    'bibliographies',
    'social',
    'stats',
]

MIDDLEWARE = [
    'django.middleware.security.SecurityMiddleware',
    'corsheaders.middleware.CorsMiddleware',
    'django.contrib.sessions.middleware.SessionMiddleware',
    'django.middleware.locale.LocaleMiddleware',
    'django.middleware.common.CommonMiddleware',
    'django.middleware.csrf.CsrfViewMiddleware',
    'django.contrib.auth.middleware.AuthenticationMiddleware',
    'django.contrib.messages.middleware.MessageMiddleware',
    'django.middleware.clickjacking.XFrameOptionsMiddleware',
]

ROOT_URLCONF = 'vulubu.urls'

TEMPLATES = [
    {
        'BACKEND': 'django.template.backends.django.DjangoTemplates',
        'DIRS': [],
        'APP_DIRS': True,
        'OPTIONS': {
            'context_processors': [
                'django.template.context_processors.request',
                'django.contrib.auth.context_processors.auth',
                'django.contrib.messages.context_processors.messages',
            ],
        },
    },
]

WSGI_APPLICATION = 'vulubu.wsgi.application'

# Custom user model from the first migration: login by e-mail
# (docs/data-model.md § 3.1).
AUTH_USER_MODEL = 'accounts.User'

AUTH_PASSWORD_VALIDATORS = [
    {'NAME': 'django.contrib.auth.password_validation.UserAttributeSimilarityValidator'},
    {'NAME': 'django.contrib.auth.password_validation.MinimumLengthValidator'},
    {'NAME': 'django.contrib.auth.password_validation.CommonPasswordValidator'},
    {'NAME': 'django.contrib.auth.password_validation.NumericPasswordValidator'},
]

DEFAULT_AUTO_FIELD = 'django.db.models.BigAutoField'

LANGUAGE_CODE = 'en'
LANGUAGES = [
    ('en', _('English')),
    ('fr', _('French')),
]
LOCALE_PATHS = [BASE_DIR / 'locale']
TIME_ZONE = 'Europe/Paris'
USE_I18N = True
USE_TZ = True

STATIC_URL = '/static/'
STATIC_ROOT = BASE_DIR / 'staticfiles'
MEDIA_URL = '/media/'
MEDIA_ROOT = BASE_DIR / 'media'

REST_FRAMEWORK = {
    'DEFAULT_AUTHENTICATION_CLASSES': [
        'accounts.authentication.TrackingJWTAuthentication',
    ],
    'DEFAULT_PERMISSION_CLASSES': [
        'rest_framework.permissions.IsAuthenticated',
    ],
    'DEFAULT_RENDERER_CLASSES': [
        'rest_framework.renderers.JSONRenderer',
    ],
    'DEFAULT_SCHEMA_CLASS': 'drf_spectacular.openapi.AutoSchema',
    'DEFAULT_THROTTLE_RATES': {
        # specifications.md § 5: authentication per IP, lookup per user
        'auth': '10/min',
        'lookup': '30/min',
        'reports': '20/hour',
        'shares': '60/hour',
    },
    'EXCEPTION_HANDLER': 'vulubu.exceptions.api_exception_handler',
}

SPECTACULAR_SETTINGS = {
    'TITLE': 'vulubu API',
    'DESCRIPTION': 'Rate and share the books, films and series you finished.',
    'VERSION': '1',
    'SERVE_INCLUDE_SCHEMA': False,
    'SCHEMA_PATH_PREFIX': '/api/v1',
    'ENUM_NAME_OVERRIDES': {
        'VisibilityEnum': 'accounts.models.Visibility',
        'BibliographyVisibilityEnum': 'bibliographies.models.BibliographyVisibility',
        'WorkTypeEnum': 'catalog.models.WorkType',
        'EntryStatusEnum': 'entries.models.Status',
        'StreamingPlatformEnum': 'entries.models.StreamingPlatform',
        'ArtworkStatusEnum': ['pending', 'ok', 'none', 'error'],
    },
}

SIMPLE_JWT = {
    'ACCESS_TOKEN_LIFETIME': timedelta(minutes=15),
    'REFRESH_TOKEN_LIFETIME': timedelta(days=30),
    'ROTATE_REFRESH_TOKENS': True,
    'BLACKLIST_AFTER_ROTATION': True,
    'UPDATE_LAST_LOGIN': True,
}

# E-mail verification link lifetime (CPT-1).
EMAIL_VERIFICATION_MAX_AGE = timedelta(days=3)

# Catalogue providers (specifications.md § 3.4). Keys are empty here and set
# from the environment in settings.dist.py: a provider without key is skipped.
GOOGLE_BOOKS_API_KEY = ''
TMDB_API_TOKEN = ''
OMDB_API_KEY = ''
# Issue #17: optional, like TMDB. Without it (or over the daily quota of 10,000
# units) a YouTube video is created from oEmbed, without duration or date.
YOUTUBE_API_KEY = ''
# Decision 33 (issue #77): the shows of DATAtourisme, sent by the server only (header
# X-API-Key), never by the app. Without a key, a show is searched in the local catalogue only.
DATATOURISME_API_KEY = ''
DATATOURISME_API_BASE_URL = 'https://api.datatourisme.fr/v1'
CATALOG_PROVIDER_URLS = {
    'openlibrary': 'https://openlibrary.org',
    'openlibrary_covers': 'https://covers.openlibrary.org',
    'googlebooks': 'https://www.googleapis.com/books/v1',
    # Issue #88: the BnF catalogue (SRU), no key; legal deposit covers French books.
    'bnf': 'https://catalogue.bnf.fr/api',
    # Issue #174: the covers shown by the BnF catalogue, by ark.
    'bnf_covers': 'https://catalogue.bnf.fr',
    'tmdb': 'https://api.themoviedb.org/3',
    'tmdb_images': 'https://image.tmdb.org/t/p/w780',
    'omdb': 'https://www.omdbapi.com',
    'tvmaze': 'https://api.tvmaze.com',
    'youtube': 'https://www.youtube.com',
    'youtube_api': 'https://www.googleapis.com/youtube/v3',
    'vimeo': 'https://vimeo.com',
    'dailymotion': 'https://api.dailymotion.com',
}
# Provider chains per work type: the first is the main one, the next ones
# are fallbacks.
CATALOG_PROVIDERS = {
    'book': ['openlibrary', 'bnf', 'googlebooks'],
    'film': ['tmdb_movie', 'omdb'],
    'series': ['tmdb_tv', 'tvmaze'],
    # Issue #17: not a chain: the platform of the pasted URL answers alone.
    'video': ['youtube', 'vimeo', 'dailymotion'],
    # Decision 33: searched by a part of the title and a town (OEU-14).
    'show': ['datatourisme'],
}
# Issue #17: the nightly check of the videos (deleted or private on the platform).
VIDEO_CHECK_BATCH = 200
CATALOG_HTTP_TIMEOUT = 10  # seconds
CATALOG_USER_AGENT = 'vulubu/0.1 (+https://github.com/rodo/vulubu)'
CATALOG_LOOKUP_CACHE_DAYS = 30
# Providers whose answers age faster: an agenda changes every day (OEU-14, rule 4).
CATALOG_LOOKUP_CACHE_HOURS = {'datatourisme': 24}
# Issue #88: an answer without any result is asked again the next day (the provider may have
# catalogued the book since), whatever the provider.
CATALOG_LOOKUP_EMPTY_CACHE_HOURS = 24
CATALOG_LOOKUP_MAX_RESULTS = 10
# Artwork processing (VIS-1): largest side kept, thumbnail width, minimal
# size of a real image (smaller files are placeholder pixels).
ARTWORK_MAX_WIDTH = 600
ARTWORK_THUMBNAIL_WIDTH = 200
ARTWORK_MIN_BYTES = 1024
ARTWORK_MAX_DOWNLOAD_BYTES = 10 * 1024 * 1024
ARTWORK_MAX_ATTEMPTS = 3
# 429, 5xx and timeouts are retried later, more times than other errors.
ARTWORK_MAX_TRANSIENT_ATTEMPTS = 10
ARTWORK_RETRY_DELAY = 60  # seconds, when the provider gives no Retry-After
# Issue #174: a work without artwork (`none` or `error`) is tried again later, at
# most once per delay (in days), at a random time of that day; then never again.
ARTWORK_LATER_DELAYS = [1, 7, 30]
# Artwork is only downloaded from these hosts (and their subdomains),
# redirects included: the URLs come from provider answers.
ARTWORK_ALLOWED_HOSTS = [
    'openlibrary.org',
    'archive.org',
    'books.google.com',
    'books.googleusercontent.com',
    'catalogue.bnf.fr',
    'image.tmdb.org',
    'media-amazon.com',
    'tvmaze.com',
]
# Hosts answering a missing image with a 5xx HTML page (the BnF catalogue, issue #174):
# such an answer means "no artwork", not a provider to ask again.
ARTWORK_HTML_ERROR_HOSTS = ['catalogue.bnf.fr']
# Uploaded images (avatars, artwork): size limit before re-encoding.
UPLOAD_MAX_BYTES = 5 * 1024 * 1024
AVATAR_SIZE = 256

# Public URL of the site, used to build absolute URLs (artwork, e-mails).
# Always set from the environment in settings.dist.py, never hard-coded.
SITE_URL = 'http://localhost:8000'

# Contact address shown on the privacy policy and account deletion pages
# (Play Store requirement). Set from the environment; empty: not shown.
CONTACT_EMAIL = ''

# Google sign-in (CPT-5): the OAuth "Web" client ID, audience of the ID tokens
# the app sends. Empty: Google sign-in is off. Set from the environment.
GOOGLE_OAUTH_CLIENT_ID = ''

# Community rankings: minimum number of shared entries for a work to be
# ranked (specifications.md, SOC-5).
RANKINGS_MIN_ENTRIES = 2

# SOC-10: recipients a user may recommend works to in 24 hours (all works together).
RECOMMENDATIONS_DAILY_LIMIT = 20

# Issue #126: days a public share link (`/s/<token>/`) stays valid.
SHARE_LINK_DAYS = 30

# SOC-11: days before a declined friend request may be sent again (decision 34).
FRIEND_REQUEST_RETRY_DAYS = 30

# BIB-2: bibliographies a user may be an author of (issue #61).
BIBLIOGRAPHIES_PER_USER_LIMIT = 100

LOGGING = {
    'version': 1,
    'disable_existing_loggers': False,
    'formatters': {
        'verbose': {'format': '{levelname} {asctime} {name} {message}', 'style': '{'},
    },
    'handlers': {
        'console': {'class': 'logging.StreamHandler', 'formatter': 'verbose'},
    },
    'root': {'handlers': ['console'], 'level': 'INFO'},
}
