from django.urls import path

from . import views

api_urlpatterns = [
    path('bibliographies/', views.BibliographyListView.as_view(), name='bibliography-list'),
    path('bibliographies/<int:pk>/', views.BibliographyDetailView.as_view(), name='bibliography-detail'),
    path('bibliographies/<int:pk>/items/', views.ItemListView.as_view(), name='bibliography-items'),
    path('bibliographies/<int:pk>/items/order/', views.ItemOrderView.as_view(), name='bibliography-items-order'),
    path('bibliographies/<int:pk>/items/<uuid:work_id>/', views.ItemDetailView.as_view(), name='bibliography-item'),
    path('users/<str:pseudo>/bibliographies/', views.UserBibliographiesView.as_view(), name='user-bibliographies'),
]
