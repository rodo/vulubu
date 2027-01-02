from drf_spectacular.utils import extend_schema_field
from django.utils.translation import gettext as _
from rest_framework import serializers

from accounts.models import Profile
from catalog.serializers import WorkSerializer
from entries.models import Entry, StreamingPlatform
from vulubu.images import media_url

from .models import FriendRequest, Recommendation, Report


class AuthorSerializer(serializers.Serializer):
    pseudo = serializers.CharField()
    avatar_url = serializers.CharField(allow_null=True)

    def to_representation(self, user):
        profile = getattr(user, 'profile', None)
        return {'pseudo': profile.pseudo if profile else '', 'avatar_url': media_url(profile.avatar) if profile else None}


class SharedEntrySerializer(serializers.ModelSerializer):
    """Someone's entry as others see it: its shared note, never its review nor its tags (decision 20)."""

    author = serializers.SerializerMethodField()
    work = WorkSerializer(read_only=True)
    performance_id = serializers.UUIDField(read_only=True, allow_null=True)
    # Issue #139: the author's latest viewing of the work, if I may see their viewings (annotated).
    latest_viewing = serializers.ChoiceField(choices=StreamingPlatform.choices, read_only=True, allow_null=True,
                                             default=None)

    class Meta:
        model = Entry
        fields = [
            'id', 'author', 'work', 'work_type', 'finished_on', 'status', 'rating_objective', 'rating_personal',
            'shared_note', 'quote', 'visibility', 'book_format', 'medium', 'language_version', 'seasons_watched',
            'performance_id', 'latest_viewing', 'created_at',
        ]

    @extend_schema_field(AuthorSerializer)
    def get_author(self, entry):
        return AuthorSerializer().to_representation(entry.user)


class ViewingSerializer(serializers.Serializer):
    """Issue #139: someone's latest viewing of a work, as the work page shows it."""

    id = serializers.UUIDField()
    author = AuthorSerializer(source='user')
    platform = serializers.ChoiceField(choices=StreamingPlatform.choices)
    created_at = serializers.DateTimeField()
    is_mine = serializers.SerializerMethodField()
    is_friend = serializers.BooleanField()

    def get_is_mine(self, viewing) -> bool:
        return viewing.user_id == self.context['viewer'].pk


class RankingRowSerializer(serializers.Serializer):
    """SOC-5: a work of a community ranking, with the figures it is ranked on."""

    work = WorkSerializer()
    count = serializers.IntegerField(help_text='finished shared entries in the period')
    rating_objective_avg = serializers.FloatField(allow_null=True)
    rating_personal_avg = serializers.FloatField(allow_null=True)


class UserSummarySerializer(serializers.ModelSerializer):
    avatar_url = serializers.SerializerMethodField()
    is_following = serializers.SerializerMethodField()

    class Meta:
        model = Profile
        fields = ['pseudo', 'bio', 'avatar_url', 'is_following']

    def get_avatar_url(self, profile) -> str | None:
        return media_url(profile.avatar)

    def get_is_following(self, profile) -> bool:
        return profile.user_id in self.context.get('following_ids', set())


class EntryCountsSerializer(serializers.Serializer):
    book = serializers.IntegerField()
    film = serializers.IntegerField()
    series = serializers.IntegerField()
    # Issue #17: left out for an app that does not know videos.
    video = serializers.IntegerField(required=False)


class PublicProfileSerializer(UserSummarySerializer):
    """SOC-4: a profile; the counts are those of the entries the reader may see."""

    date_joined = serializers.DateTimeField(source='user.date_joined')
    is_me = serializers.SerializerMethodField()
    friends_count = serializers.IntegerField()
    followers_count = serializers.IntegerField()
    following_count = serializers.IntegerField()
    entry_counts = EntryCountsSerializer()
    is_blocked = serializers.SerializerMethodField(help_text='I blocked this account (SOC-8)')
    is_friend = serializers.SerializerMethodField(help_text='we are friends (SOC-11)')
    friend_request = serializers.SerializerMethodField(
        help_text='a pending friend request between us: mine (`sent`), theirs (`received`), or `none`')

    class Meta(UserSummarySerializer.Meta):
        fields = [*UserSummarySerializer.Meta.fields, 'date_joined', 'is_me', 'friends_count', 'followers_count',
                  'following_count', 'entry_counts', 'is_blocked', 'is_friend', 'friend_request']

    def get_is_friend(self, profile) -> bool:
        return profile.user_id in self.context.get('friend_ids', set())

    @extend_schema_field(serializers.ChoiceField(choices=['none', 'sent', 'received']))
    def get_friend_request(self, profile) -> str:
        return self.context.get('friend_request', 'none')

    def get_is_blocked(self, profile) -> bool:
        return profile.user_id in self.context.get('blocked_ids', set())

    def get_is_me(self, profile) -> bool:
        return profile.user_id == self.context['request'].user.pk


class ReportSerializer(serializers.Serializer):
    """SOC-8: POST reports/ — one target: a user (`pseudo`), an entry (`entry_id`), a
    recommendation I received (`recommendation_id`, SOC-10) or a work's information (`work_id`, issue #39)."""

    pseudo = serializers.CharField(required=False, max_length=30)
    entry_id = serializers.UUIDField(required=False)
    recommendation_id = serializers.IntegerField(required=False)
    work_id = serializers.UUIDField(required=False)
    reason = serializers.ChoiceField(choices=Report.Reason.choices)
    comment = serializers.CharField(required=False, allow_blank=True, default='', max_length=1000)

    def validate(self, attrs):
        if sum(key in attrs for key in ('pseudo', 'entry_id', 'recommendation_id', 'work_id')) != 1:
            raise serializers.ValidationError(_('Report either a user, an entry, a recommendation or a work.'),
                                              code='one_target')
        return attrs


class FriendSerializer(UserSummarySerializer):
    """SOC-11: one of my friends; SOC-10: someone I can recommend a work to."""

    already_recommended = serializers.SerializerMethodField(
        help_text='a recommendation of this work from me is still pending for them')

    class Meta(UserSummarySerializer.Meta):
        fields = ['pseudo', 'avatar_url', 'already_recommended']

    def get_already_recommended(self, profile) -> bool:
        return profile.user_id in self.context.get('pending_ids', set())


class FriendRequestSerializer(serializers.ModelSerializer):
    """SOC-11: a friend request I received."""

    sender = serializers.SerializerMethodField()

    class Meta:
        model = FriendRequest
        fields = ['id', 'sender', 'created_at']

    @extend_schema_field(AuthorSerializer)
    def get_sender(self, request):
        return AuthorSerializer().to_representation(request.sender)


class RecommendSerializer(serializers.Serializer):
    """SOC-10: POST recommendations/"""

    work_id = serializers.UUIDField()
    recipients = serializers.ListField(child=serializers.CharField(max_length=30), min_length=1, max_length=50)
    message = serializers.CharField(required=False, allow_blank=True, default='',
                                    max_length=Recommendation.MESSAGE_MAX)


class RecommendationSerializer(serializers.ModelSerializer):
    """SOC-10: a recommendation in my inbox."""

    sender = serializers.SerializerMethodField()
    work = WorkSerializer(read_only=True)

    class Meta:
        model = Recommendation
        fields = ['id', 'sender', 'work', 'message', 'created_at']

    @extend_schema_field(AuthorSerializer)
    def get_sender(self, recommendation):
        return AuthorSerializer().to_representation(recommendation.sender)
