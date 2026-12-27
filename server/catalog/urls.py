from django.urls import path

from . import views

api_urlpatterns = [
    path('works/lookup/', views.WorkLookupView.as_view(), name='work-lookup'),
    path('works/', views.WorkListView.as_view(), name='work-list'),
    path('works/<uuid:pk>/', views.WorkDetailView.as_view(), name='work-detail'),
    path('works/<uuid:pk>/performances/', views.WorkPerformancesView.as_view(), name='work-performances'),
    path('works/<uuid:pk>/performances/<uuid:performance_id>/', views.PerformanceDetailView.as_view(),
         name='performance-detail'),
    path('venues/', views.VenueListView.as_view(), name='venue-list'),
    path('venues/nearby/', views.VenueNearbyView.as_view(), name='venue-nearby'),
    path('names/suggest/', views.NameSuggestView.as_view(), name='name-suggest'),
]
