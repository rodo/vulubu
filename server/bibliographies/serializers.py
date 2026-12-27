from django.utils.translation import gettext as _
from drf_spectacular.utils import extend_schema_field
from rest_framework import serializers

from catalog.serializers import ArtworkField, StrictSerializerMixin, WorkSerializer
from social.serializers import AuthorSerializer

from .models import Bibliography, BibliographyItem, BibliographyVisibility

MAX_TAGS = 20
COVERS = 4


def sorted_labels(bibliography) -> list[str]:
    return sorted((tag.label for tag in bibliography.tags.all()), key=str.lower)


class BibliographyItemSerializer(serializers.ModelSerializer):
    work = WorkSerializer(read_only=True)

    class Meta:
        model = BibliographyItem
        fields = ['work', 'position', 'comment', 'added_at']


class BibliographySummarySerializer(serializers.ModelSerializer):
    """A bibliography in a list. Tags only for its authors; `contains_work` only when the list
    is asked for a work (context `work_id`)."""

    authors = serializers.SerializerMethodField()
    work_count = serializers.SerializerMethodField()
    covers = serializers.SerializerMethodField()
    tags = serializers.SerializerMethodField()
    contains_work = serializers.SerializerMethodField()

    class Meta:
        model = Bibliography
        fields = ['id', 'title', 'visibility', 'authors', 'work_count', 'covers', 'tags', 'contains_work',
                  'created_at', 'updated_at']

    def to_representation(self, bibliography):
        data = super().to_representation(bibliography)
        if not self.is_author(bibliography):
            data.pop('tags')
        if 'contains_work' in data and self.context.get('work_id') is None:
            data.pop('contains_work')
        return data

    def get_contains_work(self, bibliography) -> bool | None:
        work_id = self.context.get('work_id')
        return None if work_id is None else any(item.work_id == work_id for item in bibliography.known_items)

    def is_author(self, bibliography) -> bool:
        user = self.context['request'].user
        return any(a.user_id == user.pk for a in bibliography.active_authors)

    @extend_schema_field(AuthorSerializer(many=True))
    def get_authors(self, bibliography):
        return [AuthorSerializer().to_representation(a.user) for a in bibliography.active_authors]

    def get_work_count(self, bibliography) -> int:
        return len(bibliography.known_items)

    def get_covers(self, bibliography) -> list[str]:
        """Thumbnails of the first works that have one, for the strip of the list."""
        field = ArtworkField()
        urls = (field.to_representation(item.work)['thumbnail_url'] for item in bibliography.known_items)
        return [url for url in urls if url][:COVERS]

    def get_tags(self, bibliography) -> list[str]:
        return sorted_labels(bibliography)


class BibliographySerializer(BibliographySummarySerializer):
    """One bibliography. The private note and the tags only for its authors (§ 3.8)."""

    items = serializers.SerializerMethodField()
    is_author = serializers.SerializerMethodField(method_name='get_is_author')
    can_delete = serializers.SerializerMethodField()

    class Meta(BibliographySummarySerializer.Meta):
        fields = ['id', 'title', 'visibility', 'public_note', 'private_note', 'tags', 'authors', 'work_count',
                  'items', 'is_author', 'can_delete', 'created_at', 'updated_at']

    def to_representation(self, bibliography):
        data = super().to_representation(bibliography)
        if not data['is_author']:
            data.pop('private_note')
        return data

    @extend_schema_field(BibliographyItemSerializer(many=True))
    def get_items(self, bibliography):
        return BibliographyItemSerializer(bibliography.known_items, many=True).data

    def get_is_author(self, bibliography) -> bool:
        return self.is_author(bibliography)

    def get_can_delete(self, bibliography) -> bool:
        user = self.context['request'].user
        if bibliography.created_by_id is not None:
            return bibliography.created_by_id == user.pk
        return self.is_author(bibliography)


class BibliographyWriteSerializer(StrictSerializerMixin, serializers.Serializer):
    title = serializers.CharField(max_length=Bibliography.TITLE_MAX)
    public_note = serializers.CharField(max_length=Bibliography.NOTE_MAX, allow_blank=True, required=False)
    private_note = serializers.CharField(max_length=Bibliography.NOTE_MAX, allow_blank=True, required=False)
    visibility = serializers.ChoiceField(choices=BibliographyVisibility.choices, required=False)
    tags = serializers.ListField(child=serializers.CharField(max_length=50), required=False, max_length=MAX_TAGS)

    def validate_title(self, value):
        value = value.strip()
        if not value:
            raise serializers.ValidationError(_('This field may not be blank.'), code='blank')
        return value

    def validate_tags(self, value):
        # Spaces squeezed, duplicates (ignoring case) dropped, as for the entry tags.
        labels = {}
        for label in value:
            label = ' '.join(label.split())
            if label:
                labels.setdefault(label.lower(), label)
        return list(labels.values())



class ItemCreateSerializer(StrictSerializerMixin, serializers.Serializer):
    work_id = serializers.UUIDField()
    comment = serializers.CharField(max_length=BibliographyItem.COMMENT_MAX, allow_blank=True, required=False,
                                    default='')


class ItemCommentSerializer(StrictSerializerMixin, serializers.Serializer):
    comment = serializers.CharField(max_length=BibliographyItem.COMMENT_MAX, allow_blank=True)


class ItemOrderSerializer(StrictSerializerMixin, serializers.Serializer):
    work_ids = serializers.ListField(child=serializers.UUIDField(), max_length=Bibliography.MAX_ITEMS,
                                     allow_empty=True)
