from django.urls import path

from . import views

api_urlpatterns = [
    path('bibliographies/', views.BibliographyListView.as_view(), name='bibliography-list'),
    path('bibliographies/<int:pk>/', views.BibliographyDetailView.as_view(), name='bibliography-detail'),
    path('users/<str:pseudo>/bibliographies/', views.UserBibliographiesView.as_view(), name='user-bibliographies'),
]
