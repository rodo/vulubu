from django.utils.translation import gettext as _
from drf_spectacular.types import OpenApiTypes
from drf_spectacular.utils import OpenApiParameter, extend_schema
from rest_framework import serializers, status
from rest_framework.exceptions import NotFound, ValidationError
from rest_framework.permissions import IsAdminUser
from rest_framework.response import Response
from rest_framework.views import APIView

from catalog.models import ArtworkStatus, WorkType

from . import services


class AdminStatsView(APIView):
    """GET admin/stats/?period=7d|30d|365d — dashboard of the admin app (staff only)."""

    permission_classes = [IsAdminUser]

    @extend_schema(
        parameters=[OpenApiParameter('period', str, enum=list(services.PERIODS), default='30d')],
        responses={200: OpenApiTypes.OBJECT},
    )
    def get(self, request):
        period = request.query_params.get('period', '30d')
        if period not in services.PERIODS:
            raise ValidationError({'period': [_('Unknown period.')]}, code='invalid_choice')
        return Response(services.stats(period))


class MissingArtworkSerializer(serializers.Serializer):
    work_id = serializers.UUIDField(source='work.id')
    type = serializers.CharField(source='work.type')
    title = serializers.CharField(source='work.title')
    year = serializers.IntegerField(source='work.year', allow_null=True)
    source = serializers.CharField(source='work.source')
    status = serializers.CharField()
    attempts = serializers.IntegerField()
    last_error = serializers.CharField(allow_null=True)
    updated_at = serializers.DateTimeField()


class AdminArtworkView(APIView):
    """ADM-3: GET admin/artwork/?type=&status=error|none — missing or failed artwork (staff only)."""

    permission_classes = [IsAdminUser]

    @extend_schema(
        parameters=[
            OpenApiParameter('type', str, enum=WorkType.values),
            OpenApiParameter('status', str, enum=[ArtworkStatus.ERROR, ArtworkStatus.NONE],
                             description='both when absent'),
        ],
        responses=MissingArtworkSerializer(many=True),
    )
    def get(self, request):
        work_type = request.query_params.get('type') or None
        state = request.query_params.get('status') or None
        if work_type is not None and work_type not in WorkType.values:
            raise ValidationError({'type': [_('Unknown type.')]}, code='invalid_choice')
        if state is not None and state not in (ArtworkStatus.ERROR, ArtworkStatus.NONE):
            raise ValidationError({'status': [_('Unknown value.')]}, code='invalid_choice')
        rows = services.missing_artwork(work_type, state)
        return Response(MissingArtworkSerializer(rows, many=True).data)


class AdminArtworkRetryView(APIView):
    """ADM-3: POST admin/artwork/{work_id}/retry/ — fetch it again (202); 404 if absent or already found."""

    permission_classes = [IsAdminUser]

    @extend_schema(request=None, responses={202: None})
    def post(self, request, work_id):
        if not services.retry_artwork(work_id):
            raise NotFound()
        return Response(status=status.HTTP_202_ACCEPTED)
