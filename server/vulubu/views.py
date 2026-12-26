from django.db import connection
from rest_framework.decorators import api_view, authentication_classes, permission_classes
from rest_framework.permissions import AllowAny
from rest_framework.response import Response

from . import android_version


@api_view(['GET'])
@authentication_classes([])
@permission_classes([AllowAny])
def health(request):
    """Liveness and database check, for monitoring and the CI smoke test."""
    with connection.cursor() as cursor:
        cursor.execute('SELECT 1')
    return Response({'status': 'ok'})


@api_view(['GET'])
@authentication_classes([])
@permission_classes([AllowAny])
def app_version(request):
    """Latest published Android app version (specifications.md § 5)."""
    return Response({
        'latest_build': android_version.ANDROID_LATEST_BUILD,
        'latest_version': android_version.ANDROID_LATEST_VERSION,
    })
