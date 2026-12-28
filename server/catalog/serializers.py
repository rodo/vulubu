from zoneinfo import available_timezones

from django.core.validators import MaxLengthValidator, RegexValidator
from django.utils.translation import gettext_lazy as _
from drf_spectacular.utils import extend_schema_field
from rest_framework import serializers

from vulubu.images import media_url

from .models import (
    BookKind, DEFAULT_TIMEZONE, DETAILS_MODELS, OPENING_ACT_FIELDS, OPENING_ACT_KINDS, STAGE_FIELDS, STAGE_KINDS,
    VENUE_INSEE_REGEX, VENUE_POSTAL_CODE_REGEX, Performance, Source, Venue, Work, WorkType,
)
from .normalize import isbn13_to_10, to_isbn13
from .providers.base import people_of
from .providers.video import URL_MAX_LENGTH, parse_video_url


class StrictSerializerMixin:
    """Refuse unknown fields: a field of another work type is an error, not ignored. So is
    a field only the server sets, such as `datatourisme_uuid` (issue #75)."""

    def to_internal_value(self, data):
        if isinstance(data, dict):
            unknown = set(data) - set(self.fields)
            if unknown:
                raise serializers.ValidationError({
                    name: [_('Unknown field for this work type.')] for name in sorted(unknown)
                }, code='unknown_field')
            read_only = sorted(name for name in data if self.fields[name].read_only)
            if read_only:
                raise serializers.ValidationError({
                    name: [_('This field is set by the server.')] for name in read_only
                }, code='read_only')
        return super().to_internal_value(data)


IMDB = RegexValidator(r'^tt[0-9]{7,10}$', _('Invalid IMDb id.'), code='invalid_imdb_id')
COUNTRY = RegexValidator(r'^[A-Z]{2}$', _('Use ISO 3166-1 alpha-2 codes.'), code='invalid_country')
WEB_URL = RegexValidator(r'^https?://', _('Give an http:// or https:// address.'), code='invalid_url')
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
    'bnf_id': {'max_length': 50, 'read_only': True},
    'channel': {'max_length': 200},
    'duration_seconds': {'min_value': 1},
    'company': {'max_length': 200},
    'duration_minutes': {'min_value': 1},
}
# Details fields never shown nor accepted: internal bookkeeping.
# Rules of one type only: a video's `url` follows other rules than a show's.
TYPE_DETAILS_RULES = {WorkType.SHOW: {'url': {'max_length': 500, 'validators': [WEB_URL]}}}
HIDDEN_DETAILS_FIELDS = {'checked_at'}


def details_serializer_class(work_type):
    model = DETAILS_MODELS[work_type]
    field_names = [f.name for f in model._meta.get_fields()
                   if f.name not in ('work', 'work_type', *HIDDEN_DETAILS_FIELDS)]
    # The checks of docs/data-model.md § 5.2, so that a bad value is a 400 and
    # not a constraint violation. Duplicates are not an input error:
    # create_work returns the existing work (OEU-5), hence no unique check.
    rules = {name: {'validators': []} for name in field_names}
    for name, extra in {**DETAILS_RULES, **TYPE_DETAILS_RULES.get(work_type, {})}.items():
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
            if work_type == WorkType.SHOW:
                check_show_fields(attrs.get('kind'), attrs)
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


def check_show_fields(kind, values: dict) -> None:
    """Decision 33: playwrights and directors belong to theatre, opera and musicals, opening
    acts to concerts; a show without kind accepts them all."""
    if not kind:
        return
    errors = {}
    for fields, kinds in ((STAGE_FIELDS, STAGE_KINDS), (OPENING_ACT_FIELDS, OPENING_ACT_KINDS)):
        if kind not in kinds:
            for name in fields:
                if values.get(name):
                    errors[name] = [_('This field does not exist for this kind of show.')]
    if errors:
        raise serializers.ValidationError(errors, code='not_for_kind')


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


ATTRIBUTION = {
    'datatourisme': {'source': 'DATAtourisme', 'license': 'Licence Ouverte Etalab 2.0'},
    # Issue #88: the records of the BnF catalogue.
    'bnf': {'source': 'BnF', 'license': 'Licence Ouverte Etalab 2.0'},
}


def attribution(source: str, producer: str | None) -> dict | None:
    """§ 7: the credit due for data reused under an open licence (« Source : DATAtourisme »
    and the producer of the record, « Source : BnF »), or None."""
    if source not in ATTRIBUTION:
        return None
    return {**ATTRIBUTION[source], 'producer': producer}


class AttributionSerializer(serializers.Serializer):
    source = serializers.CharField()
    license = serializers.CharField()
    producer = serializers.CharField(allow_null=True)


VENUE_FIELDS = ['id', 'name', 'street_address', 'postal_code', 'city', 'insee', 'country', 'latitude', 'longitude',
                'website', 'datatourisme_uuid']


class VenueSerializer(serializers.ModelSerializer):
    """A venue as the API returns it (docs/data-model.md § 5.5)."""

    class Meta:
        model = Venue
        fields = VENUE_FIELDS
        read_only_fields = VENUE_FIELDS


class VenueWriteSerializer(StrictSerializerMixin, serializers.Serializer):
    """POST venues/ (OEU-17): only the name is required; the id may come from the app."""

    id = serializers.UUIDField(required=False)
    name = serializers.CharField(max_length=200)
    street_address = serializers.CharField(max_length=300, required=False, allow_null=True)
    postal_code = serializers.RegexField(VENUE_POSTAL_CODE_REGEX, required=False, allow_null=True)
    city = serializers.CharField(max_length=200, required=False, allow_null=True)
    insee = serializers.RegexField(VENUE_INSEE_REGEX, required=False, allow_null=True)
    country = serializers.RegexField(r'^[A-Z]{2}$', required=False, allow_null=True)
    latitude = serializers.FloatField(min_value=-90, max_value=90, required=False, allow_null=True)
    longitude = serializers.FloatField(min_value=-180, max_value=180, required=False, allow_null=True)
    website = serializers.RegexField(r'^https://', max_length=500, required=False, allow_null=True)

    def to_internal_value(self, data):
        if isinstance(data, dict) and isinstance(data.get('postal_code'), str):
            data = {**data, 'postal_code': data['postal_code'].strip().upper() or None}
        return super().to_internal_value(data)

    def validate(self, attrs):
        if (attrs.get('latitude') is None) != (attrs.get('longitude') is None):
            raise serializers.ValidationError(
                {'latitude': [_('Give both the latitude and the longitude, or neither.')]}, code='invalid')
        for name in ('street_address', 'city'):
            if attrs.get(name) is not None:
                attrs[name] = attrs[name].strip() or None
        return attrs


class NameSuggestionSerializer(serializers.Serializer):
    """OEU-16: a suggested name, without anything about who typed it."""

    name = serializers.CharField()
    uses = serializers.IntegerField(help_text='shows citing this name for this role')


class NearbyQuerySerializer(StrictSerializerMixin, serializers.Serializer):
    insee = serializers.RegexField(VENUE_INSEE_REGEX)
    lat = serializers.FloatField(min_value=-90, max_value=90)
    lon = serializers.FloatField(min_value=-180, max_value=180)


class PerformanceSerializer(serializers.ModelSerializer):
    """A performance of a show, with its venue (decision 33)."""

    venue = VenueSerializer(read_only=True)

    class Meta:
        model = Performance
        fields = ['id', 'venue', 'hall', 'starts_on', 'starts_at', 'ends_at', 'timezone', 'canceled']
        read_only_fields = fields


TIMEZONES = None
MAX_PERFORMANCES_PER_REQUEST = 100


def valid_timezone(value: str) -> str:
    global TIMEZONES
    if TIMEZONES is None:
        TIMEZONES = available_timezones()
    if value not in TIMEZONES:
        raise serializers.ValidationError(_('Unknown time zone.'), code='invalid_timezone')
    return value


class PerformanceWriteSerializer(StrictSerializerMixin, serializers.Serializer):
    """A performance sent by the app: its id comes from the app (offline creation), the venue
    is required, the date and the times are optional (a time needs a date, an end a start).
    With `partial=True`, a PATCH of one of my performances (`canceled` only there)."""

    id = serializers.UUIDField()
    venue_id = serializers.UUIDField()
    hall = serializers.CharField(max_length=200, required=False, allow_null=True, allow_blank=True)
    starts_on = serializers.DateField(required=False, allow_null=True)
    starts_at = serializers.TimeField(required=False, allow_null=True)
    ends_at = serializers.TimeField(required=False, allow_null=True)
    timezone = serializers.CharField(max_length=64, required=False, validators=[valid_timezone])
    canceled = serializers.BooleanField(required=False)

    def __init__(self, *args, editing=None, **kwargs):
        # `editing`: the performance a PATCH changes; its current values fill the gaps.
        self.editing = editing
        super().__init__(*args, **kwargs)
        if editing is not None:
            self.fields.pop('id')
        else:
            self.fields.pop('canceled')

    def validate_venue_id(self, value):
        venue = Venue.objects.filter(pk=value).first()
        if venue is None:
            raise serializers.ValidationError(_('Unknown venue.'), code='unknown_venue')
        return venue

    def validate(self, attrs):
        if 'venue_id' in attrs:
            attrs['venue'] = attrs.pop('venue_id')
        if attrs.get('hall') is not None:
            attrs['hall'] = attrs['hall'].strip() or None
        current = self.editing
        merged = {name: attrs.get(name, getattr(current, name, None)) for name in ('starts_on', 'starts_at', 'ends_at')}
        if merged['starts_at'] is not None and merged['starts_on'] is None:
            raise serializers.ValidationError({'starts_at': [_('A time needs a date.')]}, code='time_needs_date')
        if merged['ends_at'] is not None and merged['starts_at'] is None:
            raise serializers.ValidationError({'ends_at': [_('An end time needs a start time.')]},
                                              code='end_needs_start')
        if current is None:
            attrs.setdefault('timezone', DEFAULT_TIMEZONE)
        return attrs


class WorkSerializer(serializers.ModelSerializer):
    details = serializers.SerializerMethodField()
    people = serializers.SerializerMethodField()
    performances = serializers.SerializerMethodField()
    attribution = serializers.SerializerMethodField()
    artwork = ArtworkField(source='*', read_only=True)

    class Meta:
        model = Work
        fields = [
            'id', 'type', 'title', 'original_title', 'year', 'original_language', 'genres', 'synopsis',
            'source', 'people', 'details', 'performances', 'attribution', 'artwork', 'created_at', 'updated_at',
        ]

    @extend_schema_field(AttributionSerializer(allow_null=True))
    def get_attribution(self, work) -> dict | None:
        # § 7: a book taken from the BnF credits it (issue #88).
        if work.type == WorkType.BOOK and work.source == Source.BNF:
            return attribution(work.source, None)
        # A show taken from DATAtourisme credits it, and the producer of its record.
        if work.type != WorkType.SHOW or work.source != Source.DATATOURISME:
            return None
        details = work.details
        return attribution(work.source, details.datatourisme_producer if details else None)

    @extend_schema_field(PerformanceSerializer(many=True))
    def get_performances(self, work) -> list:
        # Decision 33: a show comes with its performances, each with its venue (prefetched
        # by `work_prefetch` in the lists); the other types have none.
        if work.type != WorkType.SHOW:
            return []
        return PerformanceSerializer(work.performances.all(), many=True).data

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
    # Decision 33: a show has at least one performance, each with its venue.
    performances = serializers.ListField(child=serializers.DictField(), required=False,
                                         max_length=MAX_PERFORMANCES_PER_REQUEST)
    # Issue #77: the DATAtourisme record the form was filled from. Only a claim: the server
    # reads the record again before keeping it (see services.claim_datatourisme).
    datatourisme_uuid = serializers.UUIDField(required=False)

    class Meta:
        model = Work
        fields = ['id', 'type', 'title', 'original_title', 'year', 'original_language', 'genres', 'synopsis', 'details',
                  'performances', 'datatourisme_uuid']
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
        attrs['performances'] = self._performances(attrs['type'], attrs.get('performances'))
        if attrs.get('datatourisme_uuid') and attrs['type'] != WorkType.SHOW:
            raise serializers.ValidationError(
                {'datatourisme_uuid': [_('Only a show comes from DATAtourisme.')]}, code='not_a_show')
        return attrs

    @staticmethod
    def _performances(work_type, values) -> list[dict]:
        if work_type != WorkType.SHOW:
            if values:
                raise serializers.ValidationError(
                    {'performances': [_('Only a show has performances.')]}, code='not_a_show')
            return []
        if not values:
            raise serializers.ValidationError(
                {'performances': [_('A show needs at least one performance, with its venue.')]},
                code='performance_required')
        performances, errors = [], {}
        for index, value in enumerate(values):
            serializer = PerformanceWriteSerializer(data=value)
            if serializer.is_valid():
                performances.append(serializer.validated_data)
            else:
                errors[index] = serializer.errors
        if errors:
            raise serializers.ValidationError({'performances': errors})
        if len({p['id'] for p in performances}) != len(performances):
            raise serializers.ValidationError(
                {'performances': [_('Two performances have the same id.')]}, code='duplicate_id')
        return performances


class ExternalWorkSerializer(serializers.Serializer):
    """A work picked in the lookup results: the server fetches it again itself."""

    type = serializers.ChoiceField(choices=WorkType.choices)
    provider = serializers.ChoiceField(choices=[s for s in Source.values if s != Source.MANUAL])
    external_id = serializers.CharField(max_length=100)
    isbn = serializers.CharField(required=False, allow_null=True, max_length=20)

    def validate_type(self, value):
        if value == WorkType.SHOW:
            # Issue #77: a DATAtourisme result only fills the form, which the user completes
            # (credits, venue name) and sends as a manual show with its `datatourisme_uuid`.
            raise serializers.ValidationError(_('A show is sent with its form.'), code='show_needs_form')
        return value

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
    # OEU-14: a show is searched by a part of its title and a town, both required.
    city = serializers.CharField(required=False, max_length=200)

    def validate(self, attrs):
        if attrs['type'] == WorkType.SHOW:
            if not attrs.get('q'):
                raise serializers.ValidationError({'q': [_('Give a part of the title.')]}, code='required')
            if not (attrs.get('city') or '').strip():
                raise serializers.ValidationError({'city': [_('Give the town.')]}, code='city_required')
            attrs['city'] = attrs['city'].strip()
            return attrs
        if 'city' in attrs:
            raise serializers.ValidationError({'city': [_('Only shows are searched by town.')]}, code='invalid')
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


class PlaceSerializer(serializers.Serializer):
    """The place of a DATAtourisme performance: an address, never a name (OEU-17)."""

    street_address = serializers.CharField(allow_null=True)
    postal_code = serializers.CharField(allow_null=True)
    city = serializers.CharField(allow_null=True)
    insee = serializers.CharField(allow_null=True)
    country = serializers.CharField(allow_null=True)
    latitude = serializers.FloatField(allow_null=True)
    longitude = serializers.FloatField(allow_null=True)


class CandidatePerformanceSerializer(serializers.Serializer):
    starts_on = serializers.DateField(allow_null=True)
    starts_at = serializers.TimeField(allow_null=True)
    ends_at = serializers.TimeField(allow_null=True)
    timezone = serializers.CharField()
    place = PlaceSerializer(allow_null=True)
    venue_id = serializers.UUIDField(allow_null=True, help_text='the known venue at this place (100 m at most)')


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
    # A show (issue #77): what prefills its form.
    synopsis = serializers.CharField()
    performances = CandidatePerformanceSerializer(many=True)
    contact_name = serializers.CharField(allow_null=True)
    attribution = serializers.SerializerMethodField()

    @extend_schema_field(AttributionSerializer(allow_null=True))
    def get_attribution(self, candidate):
        return attribution(candidate.source, candidate.details.get('datatourisme_producer'))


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
    # Issue #24: the form, under the same rule.
    kind = serializers.ChoiceField(choices=BookKind.choices, required=False, allow_blank=True, allow_null=True)


class BookDetailsFillSerializer(serializers.Serializer):
    """Issue #39: PATCH works/{id}/ — only the publisher, the collection and the form of a book."""

    details = _BookFillValues()

    def validate_details(self, value):
        if not value:
            raise serializers.ValidationError(_('Give a publisher, a collection or a form.'), code='empty')
        return value


def _names():
    return serializers.ListField(child=serializers.CharField(max_length=200), required=False, max_length=20)


class _ShowFillValues(StrictSerializerMixin, serializers.Serializer):
    playwrights = _names()
    directors = _names()
    cast_members = _names()
    performers = _names()
    opening_acts = _names()
    company = serializers.CharField(required=False, allow_blank=True, allow_null=True, max_length=200)
    url = serializers.CharField(required=False, allow_blank=True, allow_null=True, max_length=500)

    def validate_url(self, value):
        value = (value or '').strip()
        if value:
            WEB_URL(value)
        return value or None

    def validate(self, attrs):
        for name, value in attrs.items():
            if isinstance(value, list):
                # Trimmed, without blanks nor repeats, in the given order.
                attrs[name] = list(dict.fromkeys(v.strip() for v in value if v.strip()))
        return attrs


class ShowDetailsFillSerializer(serializers.Serializer):
    """OEU-18: PATCH works/{id}/ for a show — its credits and company."""

    details = _ShowFillValues()

    def validate_details(self, value):
        if not value:
            raise serializers.ValidationError(_('Give at least one credit.'), code='empty')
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
