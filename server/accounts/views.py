from django.conf import settings
from django.contrib.auth import views as auth_views
from django.core import signing
from django.shortcuts import render
from django.urls import reverse_lazy
from django.utils.translation import gettext as _
from drf_spectacular.types import OpenApiTypes
from drf_spectacular.utils import extend_schema
from rest_framework import status
from rest_framework.exceptions import ValidationError
from rest_framework.parsers import MultiPartParser
from rest_framework.permissions import AllowAny
from rest_framework.response import Response
from rest_framework.throttling import ScopedRateThrottle
from rest_framework.views import APIView
from rest_framework_simplejwt.exceptions import TokenError
from rest_framework_simplejwt.tokens import RefreshToken
from rest_framework_simplejwt.views import TokenObtainPairView, TokenRefreshView

from vulubu import images

from . import services
from .models import User
from .serializers import (
    AvatarSerializer, DeleteAccountSerializer, EmailSerializer, EmailTokenObtainPairSerializer, LogoutSerializer, MeSerializer,
    RegisterSerializer,
)


class AuthThrottleMixin:
    """10 requests per minute and per IP on authentication (specifications.md § 5)."""

    authentication_classes = []
    permission_classes = [AllowAny]
    throttle_classes = [ScopedRateThrottle]
    throttle_scope = 'auth'


class RegisterView(AuthThrottleMixin, APIView):
    """CPT-1: create an account; a verification link is sent by e-mail."""

    @extend_schema(request=RegisterSerializer, responses={201: MeSerializer})
    def post(self, request):
        serializer = RegisterSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        user = services.register(**serializer.validated_data)
        return Response(MeSerializer(user.profile).data, status=status.HTTP_201_CREATED)


class TokenView(AuthThrottleMixin, TokenObtainPairView):
    """CPT-2: log in with e-mail and password."""

    serializer_class = EmailTokenObtainPairSerializer


class RefreshView(AuthThrottleMixin, TokenRefreshView):
    """CPT-2: new access token; the refresh token rotates and the old one is blacklisted."""


class LogoutView(AuthThrottleMixin, APIView):
    """CPT-2: blacklist the refresh token of this device."""

    @extend_schema(request=LogoutSerializer, responses={204: None})
    def post(self, request):
        serializer = LogoutSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        try:
            RefreshToken(serializer.validated_data['refresh']).blacklist()
        except TokenError:
            pass  # already invalid: the device is logged out anyway
        return Response(status=status.HTTP_204_NO_CONTENT)


class PasswordResetView(AuthThrottleMixin, APIView):
    """CPT-3: send a reset link. The answer is the same whether the account exists or not."""

    @extend_schema(request=EmailSerializer, responses={204: None})
    def post(self, request):
        serializer = EmailSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        user = User.objects.filter(email__iexact=serializer.validated_data['email'], is_active=True).first()
        if user is not None and user.has_usable_password():
            services.send_password_reset_email(user)
        return Response(status=status.HTTP_204_NO_CONTENT)


class ResendVerificationView(AuthThrottleMixin, APIView):
    """CPT-1: send the verification link again. Same answer whatever the address."""

    @extend_schema(request=EmailSerializer, responses={204: None})
    def post(self, request):
        serializer = EmailSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        user = User.objects.filter(email__iexact=serializer.validated_data['email'], is_active=True).first()
        if user is not None and user.email_verified_at is None:
            services.ensure_profile(user)
            services.send_verification_email(user)
        return Response(status=status.HTTP_204_NO_CONTENT)


class MeView(APIView):
    """CPT-4: my profile."""

    @extend_schema(responses=MeSerializer)
    def get(self, request):
        return Response(MeSerializer(services.ensure_profile(request.user)).data)

    @extend_schema(request=MeSerializer, responses=MeSerializer)
    def patch(self, request):
        serializer = MeSerializer(services.ensure_profile(request.user), data=request.data, partial=True)
        serializer.is_valid(raise_exception=True)
        serializer.save()
        return Response(serializer.data)

    @extend_schema(request=DeleteAccountSerializer, responses={204: None})
    def delete(self, request):
        """CPT-6: delete my account; the password is asked again."""
        serializer = DeleteAccountSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        if not request.user.check_password(serializer.validated_data['password']):
            raise ValidationError({'password': [_('Wrong password.')]}, code='wrong_password')
        services.delete_account(request.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


class ExportView(APIView):
    """CPT-6: GET me/export/ — all my data, as a JSON file."""

    @extend_schema(responses={200: OpenApiTypes.OBJECT})
    def get(self, request):
        response = Response(services.export_data(request.user))
        response['Content-Disposition'] = 'attachment; filename="vulubu-export.json"'
        return response


class AvatarView(APIView):
    """CPT-4: upload (re-encoded square WebP) or remove my avatar."""

    parser_classes = [MultiPartParser]

    @extend_schema(request={'multipart/form-data': AvatarSerializer}, responses=MeSerializer)
    def put(self, request):
        serializer = AvatarSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        upload = serializer.validated_data['file']
        if upload.size > settings.UPLOAD_MAX_BYTES:
            raise ValidationError({'file': ['File too large (5 MB at most).']}, code='file_too_large')
        try:
            profile = services.set_avatar(services.ensure_profile(request.user), upload.read())
        except images.InvalidImage:
            raise ValidationError({'file': ['Not a valid image.']}, code='invalid_image') from None
        return Response(MeSerializer(profile).data)

    @extend_schema(responses=MeSerializer)
    def delete(self, request):
        profile = services.ensure_profile(request.user)
        profile.avatar = None
        profile.save(update_fields=['avatar', 'updated_at'])
        return Response(MeSerializer(profile).data)


# ── Web pages opened from the e-mails ──────────────────────────────

def verify_email_page(request, token):
    try:
        services.verify_email(token)
        ok = True
    except (signing.BadSignature, User.DoesNotExist):
        ok = False
    return render(request, 'accounts/verify_email_done.html', {'ok': ok}, status=200 if ok else 400)


class PasswordResetConfirmPage(auth_views.PasswordResetConfirmView):
    template_name = 'accounts/password_reset_confirm.html'
    success_url = reverse_lazy('accounts:password-reset-complete')


class PasswordResetCompletePage(auth_views.PasswordResetCompleteView):
    template_name = 'accounts/password_reset_complete.html'
