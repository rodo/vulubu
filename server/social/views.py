import uuid

from django.shortcuts import get_object_or_404
from django.utils.translation import gettext as _
from drf_spectacular.utils import OpenApiParameter, extend_schema, inline_serializer
from rest_framework import serializers, status
from rest_framework.exceptions import NotFound, ValidationError
from rest_framework.response import Response
from rest_framework.throttling import ScopedRateThrottle
from rest_framework.views import APIView

from catalog.models import Work, WorkType
from vulubu import pagination
from vulubu.client import knows, known_types

from . import rankings, services
from .models import Block, Follow
from .serializers import (
    FriendSerializer, PublicProfileSerializer, RankingRowSerializer, RecommendationSerializer, RecommendSerializer,
    ReportSerializer, SharedEntrySerializer, UserSummarySerializer,
)

TYPE_PARAM = OpenApiParameter('type', str, enum=WorkType.values, description='only this type of work')
INBOX_LIMIT = 200
CURSOR_PARAM = OpenApiParameter('cursor', str, description='`next` of the previous page')
ENTRY_PAGE = inline_serializer('SharedEntryPage', {
    'results': SharedEntrySerializer(many=True),
    'next': serializers.CharField(allow_null=True),
})


def work_type_param(request):
    value = request.query_params.get('type') or None
    if value is not None and value not in known_types(request):
        raise ValidationError({'type': [_('Unknown type.')]}, code='invalid_choice')
    return value


def entry_page(request, queryset):
    # Issue #17: an older app never receives a type it does not know.
    queryset = queryset.filter(work_type__in=known_types(request))
    rows, next_cursor = pagination.page(queryset, request.query_params.get('cursor'))
    return Response({'results': SharedEntrySerializer(rows, many=True).data, 'next': next_cursor})


def profile_or_404(pseudo, viewer=None):
    """An active account; someone who blocked the viewer does not exist for them (SOC-8)."""
    profile = services.active_profile(pseudo)
    if profile is None or (viewer is not None and services.is_blocked_by(viewer, profile.user)):
        raise NotFound()
    return profile


class FeedView(APIView):
    """SOC-2: GET feed/?type=&cursor="""

    @extend_schema(parameters=[TYPE_PARAM, CURSOR_PARAM], responses=ENTRY_PAGE)
    def get(self, request):
        return entry_page(request, services.feed(request.user, work_type_param(request)))


def choice_param(request, name, choices, default=None):
    value = request.query_params.get(name) or default
    if value not in choices:
        if value is None:
            raise ValidationError({name: [_('This field is required.')]}, code='required')
        raise ValidationError({name: [_('Unknown value.')]}, code='invalid_choice')
    return value


class RankingsView(APIView):
    """SOC-5: GET rankings/?type=book|film|series&period=month|year|all&by=objective|personal|count"""

    @extend_schema(
        parameters=[
            OpenApiParameter('type', str, enum=WorkType.values, required=True),
            OpenApiParameter('period', str, enum=list(rankings.PERIODS), default='year',
                             description='rolling window: last 30 days, last 365 days, or all time'),
            OpenApiParameter('by', str, enum=list(rankings.ORDERS), default='objective'),
        ],
        responses=RankingRowSerializer(many=True),
    )
    def get(self, request):
        work_type = choice_param(request, 'type', known_types(request))
        period = choice_param(request, 'period', rankings.PERIODS, 'year')
        by = choice_param(request, 'by', rankings.ORDERS, 'objective')
        rows = rankings.rankings(work_type, period, by)
        return Response(RankingRowSerializer(rows, many=True).data)


class WorkEntriesView(APIView):
    """SOC-3: GET works/{id}/entries/ — the entries I may read, newest first."""

    @extend_schema(parameters=[CURSOR_PARAM], responses=ENTRY_PAGE)
    def get(self, request, pk):
        work = get_object_or_404(Work, pk=pk)
        if not knows(request, work.type):
            raise NotFound()
        return entry_page(request, services.work_entries(request.user, work))


class SharedEntryView(APIView):
    """GET shared-entries/{id}/ — one entry I may read, with the same rule as the lists (404 otherwise)."""

    @extend_schema(responses=SharedEntrySerializer)
    def get(self, request, pk):
        entry = services.shared_entry(request.user, pk)
        if entry is None or not knows(request, entry.work_type):
            raise NotFound()
        return Response(SharedEntrySerializer(entry).data)


class UserSearchView(APIView):
    """GET users/?q= — find someone to follow, by the start of their username."""

    @extend_schema(parameters=[OpenApiParameter('q', str, required=True)], responses=UserSummarySerializer(many=True))
    def get(self, request):
        query = (request.query_params.get('q') or '').strip()
        if len(query) < 2:
            raise ValidationError({'q': [_('Type at least 2 characters.')]}, code='min_length')
        profiles = list(services.search(request.user, query))
        context = {'following_ids': services.following_ids(request.user, [p.user_id for p in profiles])}
        return Response(UserSummarySerializer(profiles, many=True, context=context).data)


class UserView(APIView):
    """SOC-4: GET users/{pseudo}/"""

    @extend_schema(responses=PublicProfileSerializer)
    def get(self, request, pseudo):
        profile = profile_or_404(pseudo, request.user)
        for key, value in services.profile_figures(request.user, profile).items():
            setattr(profile, key, value)
        types = known_types(request)
        profile.entry_counts = {t: n for t, n in profile.entry_counts.items() if t in types}
        context = {
            'request': request,
            'following_ids': services.following_ids(request.user, [profile.user_id]),
            'blocked_ids': {profile.user_id} if services.has_blocked(request.user, profile.user) else set(),
        }
        return Response(PublicProfileSerializer(profile, context=context).data)


class UserEntriesView(APIView):
    """SOC-4: GET users/{pseudo}/entries/?type=&cursor="""

    @extend_schema(parameters=[TYPE_PARAM, CURSOR_PARAM], responses=ENTRY_PAGE)
    def get(self, request, pseudo):
        profile = profile_or_404(pseudo, request.user)
        return entry_page(request, services.user_entries(request.user, profile.user, work_type_param(request)))


class FollowView(APIView):
    """SOC-1: POST (idempotent) and DELETE users/{pseudo}/follow/"""

    @extend_schema(request=None, responses={201: None, 200: None})
    def post(self, request, pseudo):
        profile = profile_or_404(pseudo, request.user)
        try:
            created = services.follow(request.user, profile.user)
        except services.CannotFollowSelf:
            raise ValidationError({'non_field_errors': [_('You cannot follow yourself.')]}, code='follow_self') from None
        except services.Blocked:
            raise ValidationError({'non_field_errors': [_('Unblock this account to follow it.')]},
                                  code='blocked') from None
        return Response(status=status.HTTP_201_CREATED if created else status.HTTP_200_OK)

    @extend_schema(responses={204: None})
    def delete(self, request, pseudo):
        services.unfollow(request.user, profile_or_404(pseudo).user)
        return Response(status=status.HTTP_204_NO_CONTENT)


class MyFollowsView(APIView):
    """GET me/following/ and me/followers/"""

    direction = 'following'

    @extend_schema(responses=UserSummarySerializer(many=True))
    def get(self, request):
        if self.direction == 'following':
            rows = Follow.objects.filter(follower=request.user).select_related('followed__profile')
            profiles = [f.followed.profile for f in rows.order_by('followed__profile__pseudo')]
        else:
            rows = Follow.objects.filter(followed=request.user).select_related('follower__profile')
            profiles = [f.follower.profile for f in rows.order_by('follower__profile__pseudo')]
        context = {'following_ids': services.following_ids(request.user, [p.user_id for p in profiles])}
        return Response(UserSummarySerializer(profiles, many=True, context=context).data)


class BlockView(APIView):
    """SOC-8: POST (idempotent) and DELETE users/{pseudo}/block/"""

    @extend_schema(request=None, responses={201: None, 200: None})
    def post(self, request, pseudo):
        profile = profile_or_404(pseudo, request.user)
        try:
            created = services.block(request.user, profile.user)
        except services.CannotTargetSelf:
            raise ValidationError({'non_field_errors': [_('You cannot block yourself.')]}, code='block_self') from None
        return Response(status=status.HTTP_201_CREATED if created else status.HTTP_200_OK)

    @extend_schema(responses={204: None})
    def delete(self, request, pseudo):
        profile = services.active_profile(pseudo)
        if profile is not None:
            services.unblock(request.user, profile.user)
        return Response(status=status.HTTP_204_NO_CONTENT)


class MyBlocksView(APIView):
    """GET me/blocked/ — the accounts I blocked, to unblock them."""

    @extend_schema(responses=UserSummarySerializer(many=True))
    def get(self, request):
        rows = Block.objects.filter(blocker=request.user, blocked__is_active=True).select_related('blocked__profile')
        profiles = [b.blocked.profile for b in rows.order_by('blocked__profile__pseudo')]
        return Response(UserSummarySerializer(profiles, many=True).data)


class ReportThrottle(ScopedRateThrottle):
    """20 reports per hour and per user, even when the settings predate this rate."""

    DEFAULT_RATE = '20/hour'

    def get_rate(self):
        return self.THROTTLE_RATES.get(self.scope, self.DEFAULT_RATE)


class ReportView(APIView):
    """SOC-8: POST reports/ — handled by the moderators in the Django admin."""

    throttle_classes = [ReportThrottle]
    throttle_scope = 'reports'

    @extend_schema(request=ReportSerializer, responses={201: None})
    def post(self, request):
        serializer = ReportSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        data = serializer.validated_data
        target_user = profile_or_404(data['pseudo'], request.user).user if 'pseudo' in data else None
        try:
            services.report(request.user, data['reason'], data['comment'], target_user=target_user,
                            entry_id=data.get('entry_id'), recommendation_id=data.get('recommendation_id'),
                            work_id=data.get('work_id'))
        except services.CannotTargetSelf:
            raise ValidationError({'non_field_errors': [_('You cannot report yourself.')]},
                                  code='report_self') from None
        except services.NotReportable:
            raise NotFound() from None
        return Response(status=status.HTTP_201_CREATED)


# ── Recommendations (SOC-10) ──────────────────────────────────────

class FriendsView(APIView):
    """GET me/friends/?work= — my mutual follows, the only people I can recommend a work to."""

    @extend_schema(
        parameters=[OpenApiParameter('work', str, description='marks who already has this work pending from me')],
        responses=FriendSerializer(many=True),
    )
    def get(self, request):
        profiles = list(services.mutual_follows(request.user))
        pending = set()
        work_id = request.query_params.get('work')
        if work_id:
            work = Work.objects.filter(pk=work_id).first() if _is_uuid(work_id) else None
            if work is None:
                raise NotFound()
            pending = services.pending_recipient_ids(request.user, work)
        return Response(FriendSerializer(profiles, many=True, context={'pending_ids': pending}).data)


def _is_uuid(value) -> bool:
    try:
        uuid.UUID(str(value))
    except ValueError:
        return False
    return True


class RecommendationListView(APIView):
    """SOC-10: GET recommendations/ (my pending ones, newest first) and POST (send)."""

    @extend_schema(responses=RecommendationSerializer(many=True))
    def get(self, request):
        rows = services.inbox(request.user).filter(work__type__in=known_types(request))[:INBOX_LIMIT]
        return Response(RecommendationSerializer(rows, many=True).data)

    @extend_schema(request=RecommendSerializer,
                   responses={201: inline_serializer('RecommendResult', {'sent': serializers.IntegerField()})})
    def post(self, request):
        serializer = RecommendSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        data = serializer.validated_data
        work = get_object_or_404(Work, pk=data['work_id'])
        try:
            sent = services.recommend(request.user, work, data['recipients'], data['message'].strip())
        except services.NotMutual as e:
            raise ValidationError(
                {'non_field_errors': [_('You can only recommend a work to people who follow you back: %(pseudos)s.')
                                % {'pseudos': ', '.join(e.pseudos)}]},
                code='not_mutual') from None
        except services.DailyLimit:
            raise ValidationError(
                {'non_field_errors': [_('You have sent too many recommendations today, try again tomorrow.')]},
                code='daily_limit') from None
        return Response({'sent': sent}, status=status.HTTP_201_CREATED)


class RecommendationCountView(APIView):
    """SOC-10: GET recommendations/count/ — the badge."""

    @extend_schema(responses=inline_serializer('RecommendationCount', {'pending': serializers.IntegerField()}))
    def get(self, request):
        return Response({'pending': services.inbox(request.user).filter(work__type__in=known_types(request)).count()})


class RecommendationAnswerView(APIView):
    """SOC-10: POST recommendations/{id}/accept/ (the work is already in my list) and .../decline/"""

    accept = False

    @extend_schema(request=None, responses={204: None})
    def post(self, request, pk):
        if not services.answer(request.user, pk, self.accept):
            raise NotFound()
        return Response(status=status.HTTP_204_NO_CONTENT)
