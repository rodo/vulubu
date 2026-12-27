from django.urls import path

from . import views

api_urlpatterns = [
    path('feed/', views.FeedView.as_view(), name='feed'),
    path('rankings/', views.RankingsView.as_view(), name='rankings'),
    path('works/<uuid:pk>/entries/', views.WorkEntriesView.as_view(), name='work-entries'),
    path('shared-entries/<uuid:pk>/', views.SharedEntryView.as_view(), name='shared-entry'),
    path('users/', views.UserSearchView.as_view(), name='user-search'),
    path('users/<str:pseudo>/', views.UserView.as_view(), name='user-detail'),
    path('users/<str:pseudo>/entries/', views.UserEntriesView.as_view(), name='user-entries'),
    path('users/<str:pseudo>/follow/', views.FollowView.as_view(), name='user-follow'),
    path('users/<str:pseudo>/block/', views.BlockView.as_view(), name='user-block'),
    path('me/blocked/', views.MyBlocksView.as_view(), name='me-blocked'),
    path('reports/', views.ReportView.as_view(), name='reports'),
    path('me/following/', views.MyFollowsView.as_view(direction='following'), name='me-following'),
    path('me/followers/', views.MyFollowsView.as_view(direction='followers'), name='me-followers'),
]
