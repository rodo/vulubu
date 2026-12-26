from django.urls import path

from . import views

api_urlpatterns = [
    path('admin/stats/', views.AdminStatsView.as_view(), name='admin-stats'),
    path('admin/artwork/', views.AdminArtworkView.as_view(), name='admin-artwork'),
    path('admin/artwork/<uuid:work_id>/retry/', views.AdminArtworkRetryView.as_view(), name='admin-artwork-retry'),
]
