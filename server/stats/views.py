from django.utils.translation import gettext as _
from drf_spectacular.types import OpenApiTypes
from drf_spectacular.utils import OpenApiParameter, extend_schema
from rest_framework.exceptions import ValidationError
from rest_framework.permissions import IsAdminUser
from rest_framework.response import Response
from rest_framework.views import APIView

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
