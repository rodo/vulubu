from django.shortcuts import get_object_or_404
from django.utils.translation import gettext as _
from django.utils.translation import gettext_lazy
from drf_spectacular.utils import OpenApiParameter, extend_schema, inline_serializer
from rest_framework import serializers, status
from rest_framework.exceptions import APIException, NotFound, PermissionDenied, ValidationError
from rest_framework.response import Response
from rest_framework.throttling import ScopedRateThrottle, UserRateThrottle
from rest_framework.views import APIView

from vulubu.client import knows

from . import services
from .models import DETAILS_RELATED_NAME, NameRole, Performance, Source, Work, WorkType, work_prefetch
from .normalize import normalize_title
from .serializers import (
    BookDetailsFillSerializer, ExternalWorkSerializer, LookupQuerySerializer, LookupResultSerializer,
    ManualWorkSerializer, NameSuggestionSerializer, NearbyQuerySerializer, PerformanceSerializer, PerformanceWriteSerializer, ShowDetailsFillSerializer,
    VenueSerializer, VenueWriteSerializer, WorkDetailSerializer, WorkSerializer,
)


def user_language(user) -> str:
    profile = getattr(user, 'profile', None)
    return getattr(profile, 'language', 'fr')


# Issue #39: the names of the fields a reader may fill, as the app shows them.
FILL_LABELS = {
    'publisher': gettext_lazy('publisher'), 'collection': gettext_lazy('collection'), 'kind': gettext_lazy('form'),
    # OEU-18: the credits of a show.
    'playwrights': gettext_lazy('playwrights'), 'directors': gettext_lazy('directors'),
    'cast_members': gettext_lazy('cast'), 'performers': gettext_lazy('performers'),
    'opening_acts': gettext_lazy('opening acts'), 'company': gettext_lazy('company'),
    'url': gettext_lazy('URL'),
}


def _work(pk) -> Work:
    """A work loaded for the API, with its details (and a show's performances)."""
    work = get_object_or_404(Work, pk=pk)
    queryset = Work.objects.select_related(DETAILS_RELATED_NAME[work.type], 'artwork')
    if work.type == WorkType.SHOW:
        queryset = queryset.prefetch_related(work_prefetch())
    return queryset.get(pk=pk)


class ProviderUnavailableError(APIException):
    status_code = status.HTTP_503_SERVICE_UNAVAILABLE
    default_code = 'provider_unavailable'


class ShowLookupThrottle(UserRateThrottle):
    """specifications.md § 5: of the 30 lookups a minute, 10 for shows, because of the
    quota of the DATAtourisme key."""

    scope = 'lookup_show'
    rate = '10/min'

    def allow_request(self, request, view):
        if request.query_params.get('type') != WorkType.SHOW:
            return True
        return super().allow_request(request, view)


class WorkLookupView(APIView):
    """Search the shared catalogue, then the providers of the type (OEU-1, OEU-2)."""

    throttle_classes = [ScopedRateThrottle, ShowLookupThrottle]
    throttle_scope = 'lookup'

    @extend_schema(
        parameters=[
            OpenApiParameter('type', str, required=True, enum=WorkType.values),
            OpenApiParameter('q', str), OpenApiParameter('author', str), OpenApiParameter('isbn', str),
            OpenApiParameter('url', str, description='a video: its URL, or a shared text that contains it'),
            OpenApiParameter('city', str, description='a show: the town, required with q (OEU-14)'),
        ],
        responses=LookupResultSerializer,
    )
    def get(self, request):
        query = LookupQuerySerializer(data=request.query_params)
        query.is_valid(raise_exception=True)
        data = query.validated_data
        if data['type'] == WorkType.VIDEO:
            result = services.lookup_video(data['platform'], data['video_id'], user_language(request.user))
            return Response(LookupResultSerializer(result).data)
        if data['type'] == WorkType.SHOW:
            result = services.lookup_show(data['q'], data['city'], user_language(request.user))
            return Response(LookupResultSerializer(result).data)
        result = services.lookup(
            data['type'], query=data.get('q'), author=data.get('author'), isbn13=data.get('isbn'),
            language=user_language(request.user),
        )
        return Response(LookupResultSerializer(result).data)


class WorkListView(APIView):
    """Create a work (OEU-4), or return the catalogued one (OEU-5)."""

    @extend_schema(
        request=inline_serializer('WorkCreate', fields={
            'type': serializers.ChoiceField(choices=WorkType.values),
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
        return Response(WorkSerializer(_work(work.pk)).data,
                        status=status.HTTP_201_CREATED if created else status.HTTP_200_OK)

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
        performances = data.pop('performances')
        record = None
        if data.get('datatourisme_uuid'):
            record = services.claim_datatourisme(str(data['datatourisme_uuid']), details)
            if record is not None:
                data['source'] = Source.DATATOURISME  # credited on the show's page (§ 7)
        data.pop('datatourisme_uuid', None)
        try:
            work, created = services.create_work(work_type, data, details, request.user, work_id=work_id,
                                                 performances=performances)
            if record is not None:
                services.link_venues(work, record)
            return work, created
        except services.WorkConflict:
            raise serializers.ValidationError(
                {'id': [_('This id is already used by another work.')]}, code='conflict',
            ) from None
        except services.PerformanceConflict:
            raise serializers.ValidationError(
                {'performances': [_('A performance id is already used by another show.')]}, code='conflict',
            ) from None


class WorkDetailView(APIView):
    """A work with its details and the community figures (shared entries only)."""

    @extend_schema(responses=WorkDetailSerializer)
    def get(self, request, pk):
        work = _work(pk)
        if not knows(request, work.type):
            raise NotFound()
        return Response(WorkDetailSerializer(work).data)

    @extend_schema(request=BookDetailsFillSerializer, responses=WorkDetailSerializer)
    def patch(self, request, pk):
        """Issue #39: fill the missing publisher or collection of a book in my list (staff: replace).
        OEU-18: the same for the credits of a show."""
        work = get_object_or_404(Work, pk=pk)
        if work.type == WorkType.SHOW:
            return self._patch_show(request, work)
        serializer = BookDetailsFillSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        try:
            work = services.fill_book_details(request.user, work, serializer.validated_data['details'])
        except services.NotABook:
            raise ValidationError({'non_field_errors': [_('Only a book has a publisher and a collection.')]},
                                  code='not_a_book') from None
        except services.NotAllowed:
            raise PermissionDenied(_('Add this book to your list to complete it.')) from None
        except services.AlreadySet as e:
            raise ValidationError(
                {'non_field_errors': [_('Already filled in: %(fields)s. Report it if it is wrong.')
                                      % {'fields': ', '.join(str(FILL_LABELS[name]) for name in e.fields)}]},
                code='already_set') from None
        return Response(WorkDetailSerializer(work).data)

    def _patch_show(self, request, work):
        if not knows(request, work.type):
            raise NotFound()
        serializer = ShowDetailsFillSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        try:
            work = services.fill_show_details(request.user, work, serializer.validated_data['details'])
        except services.NotAllowed:
            raise PermissionDenied(_('Add this show to your list to complete it.')) from None
        except services.AlreadySet as e:
            raise ValidationError(
                {'non_field_errors': [_('Already filled in: %(fields)s. Report it if it is wrong.')
                                      % {'fields': ', '.join(str(FILL_LABELS[name]) for name in e.fields)}]},
                code='already_set') from None
        except services.NotForKind as e:
            raise ValidationError({name: [_('This field does not exist for this kind of show.')] for name in e.fields},
                                  code='not_for_kind') from None
        return Response(WorkDetailSerializer(work).data)


class VenueThrottle(UserRateThrottle):
    """specifications.md § 5: 60 requests per minute and per user. The rate is set here and
    not in DEFAULT_THROTTLE_RATES, which a deployed settings.py may replace without it."""

    scope = 'venues'
    rate = '60/min'


class NamesThrottle(UserRateThrottle):
    """specifications.md § 5: 60 requests per minute and per user, as `venues/`."""

    scope = 'names'
    rate = '60/min'


def _show_or_404(request, pk) -> Work:
    work = get_object_or_404(Work, pk=pk)
    if not knows(request, work.type):
        raise NotFound()
    if work.type != WorkType.SHOW:
        raise ValidationError({'non_field_errors': [_('Only a show has performances.')]}, code='not_a_show')
    return work


class WorkPerformancesView(APIView):
    """OEU-18: add a performance to a show already in the catalogue."""

    @extend_schema(request=PerformanceWriteSerializer, responses={200: PerformanceSerializer, 201: PerformanceSerializer})
    def post(self, request, pk):
        work = _show_or_404(request, pk)
        serializer = PerformanceWriteSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        try:
            performance, outcome = services.add_performance(work, serializer.validated_data, request.user)
        except services.PerformanceConflict:
            raise ValidationError({'id': [_('This id is already used by another show.')]}, code='conflict') from None
        performance = Performance.objects.select_related('venue').get(pk=performance.pk)
        data = PerformanceSerializer(performance).data
        if outcome == services.DUPLICATE:
            # The same venue, date and time: the existing performance, said so.
            data = {**data, 'code': 'already_exists'}
        return Response(data, status=status.HTTP_201_CREATED if outcome == services.CREATED else status.HTTP_200_OK)


class PerformanceDetailView(APIView):
    """Change or delete one of my performances; staff: any of them."""

    def _performance(self, request, pk, performance_id) -> Performance:
        work = _show_or_404(request, pk)
        return get_object_or_404(Performance.objects.select_related('venue'), pk=performance_id, work=work)

    @extend_schema(request=PerformanceWriteSerializer, responses=PerformanceSerializer)
    def patch(self, request, pk, performance_id):
        performance = self._performance(request, pk, performance_id)
        serializer = PerformanceWriteSerializer(data=request.data, partial=True, editing=performance)
        serializer.is_valid(raise_exception=True)
        try:
            performance = services.update_performance(request.user, performance, serializer.validated_data)
        except services.NotAllowed:
            raise PermissionDenied(_('Only who added this performance may change it.')) from None
        except services.PerformanceConflict:
            raise ValidationError({'non_field_errors': [_('This show already has this performance.')]},
                                  code='already_exists') from None
        performance = Performance.objects.select_related('venue').get(pk=performance.pk)
        return Response(PerformanceSerializer(performance).data)

    @extend_schema(responses={204: None})
    def delete(self, request, pk, performance_id):
        performance = self._performance(request, pk, performance_id)
        try:
            services.delete_performance(request.user, performance)
        except services.NotAllowed:
            raise PermissionDenied(_('Only who added this performance may delete it.')) from None
        except services.LastPerformance:
            raise ValidationError({'non_field_errors': [_('A show keeps at least one performance.')]},
                                  code='last_performance') from None
        return Response(status=status.HTTP_204_NO_CONTENT)


class VenueListView(APIView):
    """OEU-17: known venues by name (and town), or a new venue."""

    throttle_classes = [VenueThrottle]

    @extend_schema(
        parameters=[OpenApiParameter('q', str, required=True, description='part of the name, 2 characters or more'),
                    OpenApiParameter('city', str, description='a town name or its INSEE code')],
        responses=VenueSerializer(many=True),
    )
    def get(self, request):
        query = (request.query_params.get('q') or '').strip()
        if len(query) < 2:
            raise ValidationError({'q': [_('Type at least 2 characters.')]}, code='too_short')
        city = (request.query_params.get('city') or '').strip()[:200] or None
        return Response(VenueSerializer(services.search_venues(query[:200], city), many=True).data)

    @extend_schema(request=VenueWriteSerializer, responses={200: VenueSerializer, 201: VenueSerializer})
    def post(self, request):
        serializer = VenueWriteSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        data = dict(serializer.validated_data)
        venue, created = services.create_venue(data, request.user, venue_id=data.pop('id', None))
        return Response(VenueSerializer(venue).data, status=status.HTTP_201_CREATED if created else status.HTTP_200_OK)


class VenueNearbyView(APIView):
    """OEU-17: the known venue closest to a DATAtourisme address, in the same town and 100 m
    away at most; DATAtourisme gives an address but no venue name."""

    throttle_classes = [VenueThrottle]

    @extend_schema(
        parameters=[OpenApiParameter('insee', str, required=True, description='INSEE code of the town'),
                    OpenApiParameter('lat', float, required=True), OpenApiParameter('lon', float, required=True)],
        responses={200: VenueSerializer, 204: None},
    )
    def get(self, request):
        query = NearbyQuerySerializer(data=request.query_params.dict())
        query.is_valid(raise_exception=True)
        values = query.validated_data
        venue = services.nearby_venue(values['insee'], values['lat'], values['lon'])
        if venue is None:
            return Response(status=status.HTTP_204_NO_CONTENT)
        return Response(VenueSerializer(venue).data)


class NameSuggestView(APIView):
    """OEU-16: predictive input of a show's names, per role."""

    throttle_classes = [NamesThrottle]

    @extend_schema(
        parameters=[OpenApiParameter('role', str, required=True, enum=NameRole.values),
                    OpenApiParameter('q', str, required=True, description='2 characters or more')],
        responses=NameSuggestionSerializer(many=True),
    )
    def get(self, request):
        role = request.query_params.get('role')
        if role not in NameRole.values:
            raise ValidationError({'role': [_('Unknown role.')]}, code='invalid_role')
        query = (request.query_params.get('q') or '').strip()[:200]
        if len(normalize_title(query)) < 2:
            raise ValidationError({'q': [_('Type at least 2 characters.')]}, code='too_short')
        return Response(NameSuggestionSerializer(services.suggest_names(role, query), many=True).data)
