from django.shortcuts import get_object_or_404
from django.utils.translation import gettext as _
from drf_spectacular.utils import OpenApiParameter, extend_schema, inline_serializer
from rest_framework import serializers, status
from rest_framework.exceptions import APIException
from rest_framework.response import Response
from rest_framework.throttling import ScopedRateThrottle
from rest_framework.views import APIView

from . import services
from .models import DETAILS_RELATED_NAME, Work
from .serializers import (
    ExternalWorkSerializer, LookupQuerySerializer, LookupResultSerializer, ManualWorkSerializer, WorkDetailSerializer,
    WorkSerializer,
)


def user_language(user) -> str:
    profile = getattr(user, 'profile', None)
    return getattr(profile, 'language', 'fr')


class ProviderUnavailableError(APIException):
    status_code = status.HTTP_503_SERVICE_UNAVAILABLE
    default_code = 'provider_unavailable'


class WorkLookupView(APIView):
    """Search the shared catalogue, then the providers of the type (OEU-1, OEU-2)."""

    throttle_classes = [ScopedRateThrottle]
    throttle_scope = 'lookup'

    @extend_schema(
        parameters=[
            OpenApiParameter('type', str, required=True, enum=['book', 'film', 'series']),
            OpenApiParameter('q', str), OpenApiParameter('author', str), OpenApiParameter('isbn', str),
        ],
        responses=LookupResultSerializer,
    )
    def get(self, request):
        query = LookupQuerySerializer(data=request.query_params)
        query.is_valid(raise_exception=True)
        data = query.validated_data
        result = services.lookup(
            data['type'], query=data.get('q'), author=data.get('author'), isbn13=data.get('isbn'),
            language=user_language(request.user),
        )
        return Response(LookupResultSerializer(result).data)


class WorkListView(APIView):
    """Create a work (OEU-4), or return the catalogued one (OEU-5)."""

    @extend_schema(
        request=inline_serializer('WorkCreate', fields={
            'type': serializers.ChoiceField(choices=['book', 'film', 'series']),
            'provider': serializers.CharField(required=False),
            'external_id': serializers.CharField(required=False),
            'title': serializers.CharField(required=False),
        }),
        responses={200: WorkSerializer, 201: WorkSerializer},
    )
    def post(self, request):
        if 'external_id' in request.data or 'provider' in request.data:
            work, created = self._create_external(request)
        else:
            work, created = self._create_manual(request)
        work = Work.objects.select_related(DETAILS_RELATED_NAME[work.type], 'artwork').get(pk=work.pk)
        return Response(WorkSerializer(work).data, status=status.HTTP_201_CREATED if created else status.HTTP_200_OK)

    def _create_external(self, request):
        serializer = ExternalWorkSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        data = serializer.validated_data
        try:
            candidate = services.fetch_candidate(
                data['type'], data['provider'], data['external_id'], user_language(request.user),
            )
        except services.ProviderError as exc:
            raise ProviderUnavailableError(_('The provider cannot be reached. Try again later.')) from exc
        if candidate is None:
            raise serializers.ValidationError(
                {'external_id': [_('Not found at this provider.')]}, code='not_found',
            )
        return services.create_from_candidate(candidate, request.user, data.get('isbn'))

    def _create_manual(self, request):
        serializer = ManualWorkSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        data = dict(serializer.validated_data)
        work_type, details, work_id = data.pop('type'), data.pop('details'), data.pop('id', None)
        try:
            return services.create_work(work_type, data, details, request.user, work_id=work_id)
        except services.WorkConflict:
            raise serializers.ValidationError(
                {'id': [_('This id is already used by another work.')]}, code='conflict',
            ) from None


class WorkDetailView(APIView):
    """A work with its details and the community figures (shared entries only)."""

    @extend_schema(responses=WorkDetailSerializer)
    def get(self, request, pk):
        work = get_object_or_404(Work.objects.select_related('artwork'), pk=pk)
        return Response(WorkDetailSerializer(work).data)
