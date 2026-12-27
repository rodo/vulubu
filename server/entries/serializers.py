from datetime import timedelta

from django.utils import timezone
from django.utils.translation import gettext_lazy as _
from rest_framework import serializers

from accounts.models import Visibility
from catalog.models import DETAILS_RELATED_NAME, Performance, Work, WorkType
from catalog.serializers import StrictSerializerMixin, WorkSerializer

from .models import TYPE_FIELDS, BookFormat, Entry, LanguageVersion, Medium, Status

MAX_TAGS = 20


class EntrySerializer(serializers.ModelSerializer):
    """An entry as the app stores it; `work` is embedded so that sync brings the works too."""

    work = WorkSerializer(read_only=True)
    tags = serializers.SerializerMethodField()
    deleted = serializers.SerializerMethodField()
    performance_id = serializers.UUIDField(read_only=True, allow_null=True)

    class Meta:
        model = Entry
        fields = [
            'id', 'work', 'work_type', 'finished_on', 'status', 'rating_objective', 'rating_personal',
            'review', 'shared_note', 'quote', 'visibility', 'book_format', 'medium', 'language_version', 'seasons_watched',
            'performance_id', 'top_rank', 'tags', 'created_at', 'updated_at', 'deleted', 'deleted_at',
        ]

    def get_tags(self, entry) -> list[str]:
        return sorted((tag.label for tag in entry.tags.all()), key=str.lower)

    def get_deleted(self, entry) -> bool:
        return entry.deleted_at is not None


class EntryWriteSerializer(StrictSerializerMixin, serializers.Serializer):
    """Body of PUT entries/{id}/ (FIC-1, FIC-5, FIC-7)."""

    work_id = serializers.UUIDField()
    # All optional (specifications.md § 3.5): a new entry is "to read / to
    # watch", without end date, not rated (null, which is not 0).
    finished_on = serializers.DateField(required=False, allow_null=True, default=None)
    status = serializers.ChoiceField(choices=Status.choices, default=Status.PLANNED)
    rating_objective = serializers.IntegerField(min_value=0, max_value=5, required=False, allow_null=True, default=None)
    rating_personal = serializers.IntegerField(min_value=0, max_value=5, required=False, allow_null=True, default=None)
    review = serializers.CharField(max_length=5000, allow_blank=True, required=False, default='',
                                   trim_whitespace=False)
    shared_note = serializers.CharField(max_length=5000, allow_blank=True, required=False, default='',
                                        trim_whitespace=False)
    quote = serializers.CharField(max_length=500, allow_blank=True, required=False, default='')
    visibility = serializers.ChoiceField(choices=Visibility.choices, required=False)
    book_format = serializers.ChoiceField(choices=BookFormat.choices, allow_null=True, required=False)
    medium = serializers.ChoiceField(choices=Medium.choices, allow_null=True, required=False)
    language_version = serializers.ChoiceField(choices=LanguageVersion.choices, allow_null=True, required=False)
    seasons_watched = serializers.ListField(
        child=serializers.IntegerField(min_value=1, max_value=1000), allow_null=True, required=False, max_length=100,
    )
    top_rank = serializers.IntegerField(min_value=0, max_value=100000, required=False, allow_null=True, default=None)
    # Decision 33: a performance of the entry's show (FIC, specifications.md § 3.5).
    performance_id = serializers.UUIDField(required=False, allow_null=True, default=None)
    tags = serializers.ListField(
        child=serializers.CharField(max_length=50), required=False, default=list, max_length=MAX_TAGS,
    )

    def validate_finished_on(self, value):
        if value is None:
            return None
        # One day of margin: the phone may be ahead of the server's time zone.
        if value > timezone.localdate() + timedelta(days=1):
            raise serializers.ValidationError(_('The end date cannot be in the future.'), code='future_date')
        return value

    def validate_tags(self, value):
        labels = {}
        for label in value:
            label = ' '.join(label.split())
            if label:
                labels.setdefault(label.lower(), label)
        return list(labels.values())

    def validate(self, attrs):
        details = DETAILS_RELATED_NAME
        work = Work.objects.select_related(details['series']).filter(pk=attrs['work_id']).first()
        if work is None:
            raise serializers.ValidationError({'work_id': [_('Unknown work.')]}, code='unknown_work')
        errors = {}
        for name, types in TYPE_FIELDS.items():
            if attrs.get(name) is not None and work.type not in types:
                errors[name] = [_('This field does not exist for this work type.')]
        if attrs.get('status') == Status.PLANNED and attrs.get('finished_on') is not None:
            errors['finished_on'] = [_('A work still to read or watch has no end date.')]
        performance_id = attrs.pop('performance_id', None)
        if performance_id is not None:
            if work.type != WorkType.SHOW:
                errors['performance_id'] = [_('This field does not exist for this work type.')]
            else:
                attrs['performance'] = Performance.objects.filter(pk=performance_id, work=work).first()
                if attrs['performance'] is None:
                    errors['performance_id'] = [_('Not a performance of this show.')]
        if attrs.get('medium') == Medium.CINEMA and work.type != 'film':
            errors['medium'] = [_('Only films are seen at the cinema.')]
        seasons = attrs.get('seasons_watched')
        if seasons and 'seasons_watched' not in errors:
            seasons = sorted(set(seasons))
            known = getattr(work.details, 'season_count', None)
            if known and seasons[-1] > known:
                errors['seasons_watched'] = [
                    _('This series has %(count)d seasons.') % {'count': known},
                ]
            attrs['seasons_watched'] = seasons
        if errors:
            raise serializers.ValidationError(errors, code='invalid')
        attrs['work'] = work
        return attrs
