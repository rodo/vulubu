from django.urls import path

from . import views

api_urlpatterns = [
    path('auth/register/', views.RegisterView.as_view(), name='register'),
    path('auth/token/', views.TokenView.as_view(), name='token'),
    path('auth/google/', views.GoogleSignInView.as_view(), name='google-sign-in'),
    path('auth/token/refresh/', views.RefreshView.as_view(), name='token-refresh'),
    path('auth/logout/', views.LogoutView.as_view(), name='logout'),
    path('auth/password/reset/', views.PasswordResetView.as_view(), name='password-reset'),
    path('auth/verify-email/resend/', views.ResendVerificationView.as_view(), name='verify-email-resend'),
    path('me/', views.MeView.as_view(), name='me'),
    path('me/avatar/', views.AvatarView.as_view(), name='me-avatar'),
    path('me/export/', views.ExportView.as_view(), name='me-export'),
]

app_name = 'accounts'
urlpatterns = [
    path('verify-email/<str:token>/', views.verify_email_page, name='verify-email'),
    path('reset/<uidb64>/<token>/', views.PasswordResetConfirmPage.as_view(), name='password-reset-confirm'),
    path('reset/done/', views.PasswordResetCompletePage.as_view(), name='password-reset-complete'),
    # Public pages the Play Store asks for (privacy policy, account deletion).
    path('privacy/', views.legal_page, {'page': 'privacy'}, name='privacy'),
    path('delete/', views.legal_page, {'page': 'delete'}, name='account-deletion'),
]
