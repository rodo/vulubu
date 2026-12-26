from django.contrib import admin
from django.urls import include, path

from . import views

api_v1 = [
    path('health/', views.health, name='health'),
    path('app/version/', views.app_version, name='app-version'),
]

urlpatterns = [
    path('admin/', admin.site.urls),
    path('api/v1/', include((api_v1, 'api'), namespace='v1')),
]
