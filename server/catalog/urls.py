from django.urls import path

from . import views

api_urlpatterns = [
    path('works/lookup/', views.WorkLookupView.as_view(), name='work-lookup'),
    path('works/', views.WorkListView.as_view(), name='work-list'),
    path('works/<uuid:pk>/', views.WorkDetailView.as_view(), name='work-detail'),
]
