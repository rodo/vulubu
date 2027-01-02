from django.urls import path

from . import views

api_urlpatterns = [
    path('feed/', views.FeedView.as_view(), name='feed'),
    path('rankings/', views.RankingsView.as_view(), name='rankings'),
    path('works/<uuid:pk>/entries/', views.WorkEntriesView.as_view(), name='work-entries'),
    path('works/<uuid:pk>/viewings/', views.WorkViewingsView.as_view(), name='work-viewings'),
    path('entries/<uuid:pk>/share/', views.ShareView.as_view(), name='entry-share'),
    path('shared-entries/<uuid:pk>/', views.SharedEntryView.as_view(), name='shared-entry'),
    path('users/', views.UserSearchView.as_view(), name='user-search'),
    path('users/<str:pseudo>/', views.UserView.as_view(), name='user-detail'),
    path('users/<str:pseudo>/entries/', views.UserEntriesView.as_view(), name='user-entries'),
    path('users/<str:pseudo>/follow/', views.FollowView.as_view(), name='user-follow'),
    path('users/<str:pseudo>/friend/', views.FriendView.as_view(), name='user-friend'),
    path('users/<str:pseudo>/block/', views.BlockView.as_view(), name='user-block'),
    path('me/blocked/', views.MyBlocksView.as_view(), name='me-blocked'),
    path('reports/', views.ReportView.as_view(), name='reports'),
    path('me/following/', views.MyFollowsView.as_view(direction='following'), name='me-following'),
    path('me/followers/', views.MyFollowsView.as_view(direction='followers'), name='me-followers'),
    path('me/friends/', views.FriendsView.as_view(), name='me-friends'),
    path('me/friend-requests/', views.FriendRequestListView.as_view(), name='me-friend-requests'),
    path('me/friend-requests/count/', views.FriendRequestCountView.as_view(), name='me-friend-requests-count'),
    path('friend-requests/<int:pk>/accept/', views.FriendRequestAnswerView.as_view(accept=True),
         name='friend-request-accept'),
    path('friend-requests/<int:pk>/decline/', views.FriendRequestAnswerView.as_view(), name='friend-request-decline'),
    path('recommendations/', views.RecommendationListView.as_view(), name='recommendations'),
    path('recommendations/count/', views.RecommendationCountView.as_view(), name='recommendations-count'),
    path('recommendations/<int:pk>/accept/', views.RecommendationAnswerView.as_view(accept=True),
         name='recommendation-accept'),
    path('recommendations/<int:pk>/decline/', views.RecommendationAnswerView.as_view(),
         name='recommendation-decline'),
]

# Issue #126: the public page of a share link, outside the API.
page_urlpatterns = [
    path('s/<str:token>/', views.share_page, name='share-page'),
]
