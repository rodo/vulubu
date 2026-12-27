from django.core.validators import MaxLengthValidator, RegexValidator
from django.utils.translation import gettext_lazy as _
from drf_spectacular.utils import extend_schema_field
from rest_framework import serializers

from vulubu.images import media_url

from .models import DETAILS_MODELS, Source, Work, WorkType
from .normalize import isbn13_to_10, to_isbn13
from .providers.base import people_of
from .providers.video import URL_MAX_LENGTH, parse_video_url


class StrictSerializerMixin:
    """Refuse unknown fields: a field of another work type is an error, not ignored."""

    def to_internal_value(self, data):
        if isinstance(data, dict):
            unknown = set(data) - set(self.fields)
            if unknown:
                raise serializers.ValidationError({
                    name: [_('Unknown field for this work type.')] for name in sorted(unknown)
                }, code='unknown_field')
        return super().to_internal_value(data)


IMDB = RegexValidator(r'^tt[0-9]{7,10}$', _('Invalid IMDb id.'), code='invalid_imdb_id')
COUNTRY = RegexValidator(r'^[A-Z]{2}$', _('Use ISO 3166-1 alpha-2 codes.'), code='invalid_country')
DETAILS_RULES = {
    'isbn13': {'max_length': 20},
    'isbn10': {'max_length': 20},
    'publisher': {'max_length': 200},
    'collection': {'max_length': 200},
    'network': {'max_length': 200},
    'page_count': {'min_value': 1},
    'runtime_minutes': {'min_value': 1},
    'episode_runtime_minutes': {'min_value': 1},
    'season_count': {'min_value': 0},
    'episode_count': {'min_value': 0},
    'first_year': {'min_value': 1900, 'max_value': 2100},
    'last_year': {'min_value': 1900, 'max_value': 2100},
    'tmdb_id': {'min_value': 1},
    'tvmaze_id': {'min_value': 1},
    'imdb_id': {'validators': [IMDB]},
    'openlibrary_id': {'max_length': 50},
    'googlebooks_id': {'max_length': 50},
    'channel': {'max_length': 200},
    'duration_seconds': {'min_value': 1},
}
# Details fields never shown nor accepted: internal bookkeeping.
HIDDEN_DETAILS_FIELDS = {'checked_at'}


def details_serializer_class(work_type):
    model = DETAILS_MODELS[work_type]
    field_names = [f.name for f in model._meta.get_fields()
                   if f.name not in ('work', 'work_type', *HIDDEN_DETAILS_FIELDS)]
    # The checks of docs/data-model.md § 5.2, so that a bad value is a 400 and
    # not a constraint violation. Duplicates are not an input error:
    # create_work returns the existing work (OEU-5), hence no unique check.
    rules = {name: {'validators': []} for name in field_names}
    for name, extra in DETAILS_RULES.items():
        if name in rules:
            rules[name].update(extra)

    class DetailsSerializer(StrictSerializerMixin, serializers.ModelSerializer):
        class Meta:
            fields = field_names
            ref_name = f'{work_type.capitalize()}Details'
            validators = []
            extra_kwargs = rules

        def get_fields(self):
            fields = super().get_fields()
            for name, field in fields.items():
                if isinstance(field, serializers.ListField):
                    field.child = serializers.CharField(max_length=200)
                    field.child.bind('', field)
                    field.max_length = 20
                    if name == 'countries':
                        field.child.validators.append(COUNTRY)
            return fields

        def validate(self, attrs):
            if attrs.get('first_year') and attrs.get('last_year') and attrs['last_year'] < attrs['first_year']:
                raise serializers.ValidationError(
                    {'last_year': [_('Must not be before the first year.')]}, code='invalid')
            if work_type == WorkType.BOOK:
                isbn = attrs.get('isbn13') or attrs.get('isbn10')
                if isbn:
                    isbn13 = to_isbn13(isbn)
                    if not isbn13:
                        raise serializers.ValidationError({'isbn13': [_('Invalid ISBN.')]}, code='invalid_isbn')
                    attrs['isbn13'], attrs['isbn10'] = isbn13, isbn13_to_10(isbn13)
            return attrs

    DetailsSerializer.Meta.model = model
    DetailsSerializer.__name__ = f'{work_type.capitalize()}DetailsSerializer'
    return DetailsSerializer


DETAILS_SERIALIZERS = {work_type: details_serializer_class(work_type) for work_type in WorkType.values}


class ArtworkSerializer(serializers.Serializer):
    status = serializers.ChoiceField(choices=['pending', 'ok', 'none', 'error'])
    url = serializers.URLField(allow_null=True)
    thumbnail_url = serializers.URLField(allow_null=True)
    width = serializers.IntegerField(allow_null=True, required=False)
    height = serializers.IntegerField(allow_null=True, required=False)


@extend_schema_field(ArtworkSerializer)
class ArtworkField(serializers.Field):
    def to_representation(self, work):
        if work.type == WorkType.VIDEO:
            # Issue #17: the platform's image, linked and not stored.
            thumbnail = getattr(work.details, 'thumbnail_url', None)
            return {'status': 'ok' if thumbnail else 'none', 'url': thumbnail, 'thumbnail_url': thumbnail}
        artwork = getattr(work, 'artwork', None)
        if artwork is None:
            return {'status': 'none', 'url': None, 'thumbnail_url': None}
        return {
            'status': artwork.status,
            'url': media_url(artwork.image),
            'thumbnail_url': media_url(artwork.thumbnail),
            'width': artwork.width,
            'height': artwork.height,
        }


class WorkSerializer(serializers.ModelSerializer):
    details = serializers.SerializerMethodField()
    people = serializers.SerializerMethodField()
    artwork = ArtworkField(source='*', read_only=True)

    class Meta:
        model = Work
        fields = [
            'id', 'type', 'title', 'original_title', 'year', 'original_language', 'genres', 'synopsis',
            'source', 'people', 'details', 'artwork', 'created_at', 'updated_at',
        ]

    def get_details(self, work) -> dict:
        details = work.details
        return DETAILS_SERIALIZERS[work.type](details).data if details else {}

    def get_people(self, work) -> list[str]:
        details = work.details
        return people_of(details, work.type) if details else []


class ManualWorkSerializer(StrictSerializerMixin, serializers.ModelSerializer):
    """A work typed by hand (OEU-4). The id may come from the app (offline creation)."""

    id = serializers.UUIDField(required=False)
    details = serializers.DictField(required=False, default=dict)

    class Meta:
        model = Work
        fields = ['id', 'type', 'title', 'original_title', 'year', 'original_language', 'genres', 'synopsis', 'details']
        validators = []  # an existing id is handled by create_work, not refused here

    def get_fields(self):
        fields = super().get_fields()
        fields['title'].max_length = 500
        fields['title'].validators.append(MaxLengthValidator(500))
        fields['original_title'].validators.append(MaxLengthValidator(500))
        fields['synopsis'].validators.append(MaxLengthValidator(2000))
        fields['original_language'].validators.append(
            RegexValidator(r'^[a-z]{2,3}$', _('Use an ISO 639 code.'), code='invalid_language'))
        fields['genres'].child = serializers.CharField(max_length=100)
        fields['genres'].child.bind('', fields['genres'])
        fields['genres'].max_length = 10
        return fields

    def validate_title(self, value):
        value = value.strip()
        if not value:
            raise serializers.ValidationError(_('This field may not be blank.'), code='blank')
        return value

    def validate_year(self, value):
        if value is not None and not 1000 <= value <= 2100:
            raise serializers.ValidationError(_('Invalid year.'), code='invalid_year')
        return value

    def validate_type(self, value):
        if value == WorkType.VIDEO:
            # Issue #17: a video is only added from a recognised URL.
            raise serializers.ValidationError(_('A video is added from its URL.'), code='video_needs_url')
        return value

    def validate(self, attrs):
        details = DETAILS_SERIALIZERS[attrs['type']](data=attrs.get('details') or {})
        if not details.is_valid():
            raise serializers.ValidationError({'details': details.errors})
        attrs['details'] = details.validated_data
        attrs['source'] = Source.MANUAL
        return attrs


class ExternalWorkSerializer(serializers.Serializer):
    """A work picked in the lookup results: the server fetches it again itself."""

    type = serializers.ChoiceField(choices=WorkType.choices)
    provider = serializers.ChoiceField(choices=[s for s in Source.values if s != Source.MANUAL])
    external_id = serializers.CharField(max_length=100)
    isbn = serializers.CharField(required=False, allow_null=True, max_length=20)

    def validate_isbn(self, value):
        if value is None:
            return None
        isbn13 = to_isbn13(value)
        if not isbn13:
            raise serializers.ValidationError(_('Invalid ISBN.'), code='invalid_isbn')
        return isbn13


class LookupQuerySerializer(serializers.Serializer):
    type = serializers.ChoiceField(choices=WorkType.choices)
    q = serializers.CharField(required=False, min_length=2, max_length=200)
    author = serializers.CharField(required=False, max_length=200)
    isbn = serializers.CharField(required=False, max_length=20)
    # Issue #17: the URL of a video, or a shared text that contains it.
    url = serializers.CharField(required=False, max_length=2 * URL_MAX_LENGTH)

    def validate(self, attrs):
        if attrs['type'] == WorkType.VIDEO:
            if 'url' not in attrs:
                raise serializers.ValidationError({'url': [_('Give the URL of the video.')]}, code='required')
            parsed = parse_video_url(attrs['url'])
            if parsed is None:
                raise serializers.ValidationError(
                    {'non_field_errors': [_('Only YouTube, Vimeo and Dailymotion videos are supported.')]},
                    code='unsupported_platform')
            attrs['platform'], attrs['video_id'] = parsed
            return attrs
        if 'url' in attrs:
            raise serializers.ValidationError({'url': [_('Only videos are found by URL.')]}, code='invalid')
        if 'isbn' in attrs:
            if attrs['type'] != WorkType.BOOK:
                raise serializers.ValidationError({'isbn': [_('Only books have an ISBN.')]}, code='invalid')
            isbn13 = to_isbn13(attrs['isbn'])
            if not isbn13:
                raise serializers.ValidationError({'isbn': [_('Invalid ISBN.')]}, code='invalid_isbn')
            attrs['isbn'] = isbn13
        elif not attrs.get('q'):
            raise serializers.ValidationError({'q': [_('Give a title (or an ISBN for a book).')]}, code='required')
        return attrs


class CandidateSerializer(serializers.Serializer):
    type = serializers.CharField()
    provider = serializers.CharField(source='source')
    external_id = serializers.CharField()
    title = serializers.CharField()
    original_title = serializers.CharField(allow_null=True)
    year = serializers.IntegerField(allow_null=True)
    people = serializers.ListField(child=serializers.CharField())
    details = serializers.DictField()
    artwork_url = serializers.CharField(allow_null=True)
    work_id = serializers.UUIDField(allow_null=True)


class LookupResultSerializer(serializers.Serializer):
    local = WorkSerializer(many=True)
    external = CandidateSerializer(many=True)
    provider = serializers.CharField(allow_null=True)
    providers_failed = serializers.BooleanField()


class WorkStatsSerializer(serializers.Serializer):
    entry_count = serializers.IntegerField()
    rating_objective_avg = serializers.FloatField(allow_null=True)
    rating_personal_avg = serializers.FloatField(allow_null=True)


class _BookFillValues(serializers.Serializer):
    publisher = serializers.CharField(required=False, allow_blank=True, allow_null=True, max_length=200)
    collection = serializers.CharField(required=False, allow_blank=True, allow_null=True, max_length=200)


class BookDetailsFillSerializer(serializers.Serializer):
    """Issue #39: PATCH works/{id}/ — only the publisher and the collection of a book."""

    details = _BookFillValues()

    def validate_details(self, value):
        if not value:
            raise serializers.ValidationError(_('Give a publisher or a collection.'), code='empty')
        return value


class WorkDetailSerializer(WorkSerializer):
    """`works/{id}/`: the averages count only entries shared with followers or the public."""

    stats = serializers.SerializerMethodField()

    class Meta(WorkSerializer.Meta):
        fields = [*WorkSerializer.Meta.fields, 'stats']

    @extend_schema_field(WorkStatsSerializer)
    def get_stats(self, work) -> dict:
        from django.db.models import Avg, Count, Q

        from social.visibility import shared_entries

        # data-model.md § 6.1: shared entries only, whoever reads; readers are
        # the finished entries; an average skips the missing ratings.
        figures = shared_entries().filter(work=work).aggregate(
            entry_count=Count('id', filter=Q(status='finished')), rating_objective_avg=Avg('rating_objective'),
            rating_personal_avg=Avg('rating_personal'),
        )
        for key in ('rating_objective_avg', 'rating_personal_avg'):
            if figures[key] is not None:
                figures[key] = round(float(figures[key]), 2)
        return figures
