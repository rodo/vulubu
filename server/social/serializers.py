from drf_spectacular.utils import extend_schema_field
from rest_framework import serializers

from accounts.models import Profile
from catalog.serializers import WorkSerializer
from entries.models import Entry
from vulubu.images import media_url


class AuthorSerializer(serializers.Serializer):
    pseudo = serializers.CharField()
    avatar_url = serializers.CharField(allow_null=True)

    def to_representation(self, user):
        profile = getattr(user, 'profile', None)
        return {'pseudo': profile.pseudo if profile else '', 'avatar_url': media_url(profile.avatar) if profile else None}


class SharedEntrySerializer(serializers.ModelSerializer):
    """Someone's entry as others see it: no tags (they organise the author's own list)."""

    author = serializers.SerializerMethodField()
    work = WorkSerializer(read_only=True)

    class Meta:
        model = Entry
        fields = [
            'id', 'author', 'work', 'work_type', 'finished_on', 'status', 'rating_objective', 'rating_personal',
            'review', 'quote', 'visibility', 'book_format', 'medium', 'language_version', 'seasons_watched',
            'created_at',
        ]

    @extend_schema_field(AuthorSerializer)
    def get_author(self, entry):
        return AuthorSerializer().to_representation(entry.user)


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


class PublicProfileSerializer(UserSummarySerializer):
    """SOC-4: a profile; the counts are those of the entries the reader may see."""

    date_joined = serializers.DateTimeField(source='user.date_joined')
    is_me = serializers.SerializerMethodField()
    followers_count = serializers.IntegerField()
    following_count = serializers.IntegerField()
    entry_counts = EntryCountsSerializer()

    class Meta(UserSummarySerializer.Meta):
        fields = [*UserSummarySerializer.Meta.fields, 'date_joined', 'is_me', 'followers_count', 'following_count',
                  'entry_counts']

    def get_is_me(self, profile) -> bool:
        return profile.user_id == self.context['request'].user.pk
