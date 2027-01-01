from django.urls import path

from . import views

api_urlpatterns = [
    path('entries/', views.EntryListView.as_view(), name='entry-list'),
    path('entries/<uuid:pk>/', views.EntryDetailView.as_view(), name='entry-detail'),
    path('me/borrowed/', views.BorrowedBooksView.as_view(), name='me-borrowed'),
]
