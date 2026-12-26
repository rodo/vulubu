from django.urls import path

from . import views

api_urlpatterns = [
    path('admin/stats/', views.AdminStatsView.as_view(), name='admin-stats'),
]
