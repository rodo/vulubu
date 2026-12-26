from django.db import connection
from drf_spectacular.utils import extend_schema, inline_serializer
from rest_framework import serializers
from rest_framework.decorators import api_view, authentication_classes, permission_classes
from rest_framework.permissions import AllowAny
from rest_framework.response import Response

from . import android_version


@extend_schema(responses=inline_serializer('Health', {'status': serializers.CharField()}))
@api_view(['GET'])
@authentication_classes([])
@permission_classes([AllowAny])
def health(request):
    """Liveness and database check, for monitoring and the CI smoke test."""
    with connection.cursor() as cursor:
        cursor.execute('SELECT 1')
    return Response({'status': 'ok'})


@extend_schema(responses=inline_serializer('AppVersion', {
    'latest_build': serializers.IntegerField(),
    'latest_version': serializers.CharField(),
}))
@api_view(['GET'])
@authentication_classes([])
@permission_classes([AllowAny])
def app_version(request):
    """Latest published Android app version (specifications.md § 5)."""
    return Response({
        'latest_build': android_version.ANDROID_LATEST_BUILD,
        'latest_version': android_version.ANDROID_LATEST_VERSION,
    })
