from django.conf import settings
from django.conf.urls.static import static
from django.contrib import admin
from django.urls import include, path

from accounts.urls import api_urlpatterns as accounts_api
from bibliographies.urls import api_urlpatterns as bibliographies_api
from catalog.urls import api_urlpatterns as catalog_api
from entries.urls import api_urlpatterns as entries_api
from social.urls import api_urlpatterns as social_api
from social.urls import page_urlpatterns as social_pages
from stats.urls import api_urlpatterns as stats_api

from . import views

api_v1 = [
    path('health/', views.health, name='health'),
    path('app/version/', views.app_version, name='app-version'),
    *accounts_api,
    *catalog_api,
    *entries_api,
    *bibliographies_api,
    *social_api,
    *stats_api,
]

urlpatterns = [
    path('admin/', admin.site.urls),
    path('api/v1/', include((api_v1, 'api'), namespace='v1')),
    path('accounts/', include('accounts.urls')),
    *social_pages,
]

if settings.DEBUG:
    # In production nginx serves /media/ itself (specifications.md § 8).
    urlpatterns += static(settings.MEDIA_URL, document_root=settings.MEDIA_ROOT)
