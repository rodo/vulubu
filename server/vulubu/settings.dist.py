"""Template for the machine-specific `settings.py` (not committed).

    cp vulubu/settings.dist.py vulubu/settings.py

Every machine-specific value comes from the environment (see
`../deploy/.env.example`). Never write a secret or a host name here.
"""
import os

from .settings_base import *  # noqa: F401, F403

SECRET_KEY = os.environ['DJANGO_SECRET_KEY']

DEBUG = os.environ.get('DJANGO_DEBUG', 'false').lower() == 'true'

SITE_URL = os.environ.get('SITE_URL', 'http://localhost:8000')

ALLOWED_HOSTS = [h for h in os.environ.get('ALLOWED_HOSTS', 'localhost,127.0.0.1').split(',') if h]

DATABASES = {
    'default': {
        'ENGINE': 'django.db.backends.postgresql',
        'NAME': os.environ.get('DB_NAME', 'vulubu'),
        'USER': os.environ.get('DB_USER', 'vulubu'),
        'PASSWORD': os.environ.get('DB_PASSWORD', ''),
        'HOST': os.environ.get('DB_HOST', 'localhost'),
        'PORT': os.environ.get('DB_PORT', '5432'),
    }
}

CORS_ALLOWED_ORIGINS = [o for o in os.environ.get('CORS_ALLOWED_ORIGINS', '').split(',') if o]
CSRF_TRUSTED_ORIGINS = [o for o in os.environ.get('CSRF_TRUSTED_ORIGINS', '').split(',') if o]

DEFAULT_FROM_EMAIL = os.environ.get('DEFAULT_FROM_EMAIL', 'noreply@localhost')
EMAIL_HOST = os.environ.get('EMAIL_HOST', 'localhost')
EMAIL_PORT = int(os.environ.get('EMAIL_PORT', '25'))
EMAIL_HOST_USER = os.environ.get('EMAIL_HOST_USER', '')
EMAIL_HOST_PASSWORD = os.environ.get('EMAIL_HOST_PASSWORD', '')
EMAIL_USE_TLS = os.environ.get('EMAIL_USE_TLS', 'false').lower() == 'true'

# External catalogue providers (specifications.md § 3.4). A provider whose
# key is empty is skipped.
GOOGLE_BOOKS_API_KEY = os.environ.get('GOOGLE_BOOKS_API_KEY', '')
TMDB_API_TOKEN = os.environ.get('TMDB_API_TOKEN', '')
GOOGLE_OAUTH_CLIENT_ID = os.environ.get('GOOGLE_OAUTH_CLIENT_ID', '')
CONTACT_EMAIL = os.environ.get('CONTACT_EMAIL', '')
OMDB_API_KEY = os.environ.get('OMDB_API_KEY', '')
# Issue #17: duration and date of YouTube videos (optional: oEmbed alone without it).
YOUTUBE_API_KEY = os.environ.get('YOUTUBE_API_KEY', '')
# Issue #77: the shows of DATAtourisme (quota of 1,000 requests per hour for the key).
DATATOURISME_API_KEY = os.environ.get('DATATOURISME_API_KEY', '')
DATATOURISME_API_BASE_URL = os.environ.get('DATATOURISME_API_BASE_URL', 'https://api.datatourisme.fr/v1')

# Throttle rates can be raised from the environment (load tests in CI).
REST_FRAMEWORK['DEFAULT_THROTTLE_RATES'] = {  # noqa: F405
    'auth': os.environ.get('THROTTLE_AUTH_RATE', '10/min'),
    'lookup': os.environ.get('THROTTLE_LOOKUP_RATE', '30/min'),
    'reports': os.environ.get('THROTTLE_REPORTS_RATE', '20/hour'),
}

if not DEBUG:
    SECURE_PROXY_SSL_HEADER = ('HTTP_X_FORWARDED_PROTO', 'https')
    SESSION_COOKIE_SECURE = os.environ.get('SESSION_COOKIE_SECURE', 'true').lower() == 'true'
    CSRF_COOKIE_SECURE = os.environ.get('CSRF_COOKIE_SECURE', 'true').lower() == 'true'
