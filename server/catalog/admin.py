from django.contrib import admin
from django.utils.translation import gettext_lazy as _

from .models import (
    Artwork, BookDetails, FilmDetails, LookupCache, NameSuggestion, Performance, SeriesDetails, ShowDetails, Venue,
    VideoDetails, Work,
)


class BookDetailsInline(admin.StackedInline):
    model = BookDetails
    can_delete = False


class FilmDetailsInline(admin.StackedInline):
    model = FilmDetails
    can_delete = False


class SeriesDetailsInline(admin.StackedInline):
    model = SeriesDetails
    can_delete = False


class VideoDetailsInline(admin.StackedInline):
    model = VideoDetails
    can_delete = False
    readonly_fields = ['platform', 'video_id', 'url', 'unavailable_at', 'checked_at']


class ShowDetailsInline(admin.StackedInline):
    model = ShowDetails
    can_delete = False
    readonly_fields = ['datatourisme_uuid', 'datatourisme_producer']


class PerformanceInline(admin.TabularInline):
    """The performances of a show (decision 33); a show keeps at least one."""

    model = Performance
    extra = 0
    fields = ['id', 'venue', 'hall', 'starts_on', 'starts_at', 'ends_at', 'timezone', 'canceled', 'created_by']
    readonly_fields = ['created_by']
    raw_id_fields = ['venue']


class ArtworkInline(admin.StackedInline):
    model = Artwork
    can_delete = False
    readonly_fields = ['image', 'thumbnail', 'content_sha256', 'width', 'height', 'fetched_at', 'attempts']


INLINES = {'book': BookDetailsInline, 'film': FilmDetailsInline, 'series': SeriesDetailsInline,
           'video': VideoDetailsInline, 'show': ShowDetailsInline}


@admin.register(Work)
class WorkAdmin(admin.ModelAdmin):
    list_display = ['title', 'type', 'year', 'source', 'created_at']
    list_filter = ['type', 'source']
    search_fields = ['title', 'title_normalized', 'original_title']
    readonly_fields = ['id', 'created_by', 'created_at', 'updated_at']
    ordering = ['-created_at']

    def get_inlines(self, request, obj):
        if obj is None:
            return []
        # A video's thumbnail is a link of its details, not a stored artwork (issue #17).
        if obj.type == 'video':
            return [INLINES[obj.type]]
        if obj.type == 'show':
            return [INLINES[obj.type], PerformanceInline, ArtworkInline]
        return [INLINES[obj.type], ArtworkInline]


@admin.register(Artwork)
class ArtworkAdmin(admin.ModelAdmin):
    list_display = ['work', 'kind', 'status', 'provider', 'attempts', 'updated_at']
    list_filter = ['status', 'provider', 'kind']
    search_fields = ['work__title']
    raw_id_fields = ['work', 'uploaded_by']


@admin.register(LookupCache)
class LookupCacheAdmin(admin.ModelAdmin):
    list_display = ['work_type', 'provider', 'query_key', 'fetched_at']
    list_filter = ['work_type', 'provider']
    search_fields = ['query_key']


@admin.register(Venue)
class VenueAdmin(admin.ModelAdmin):
    list_display = ['name', 'city', 'postal_code', 'country', 'created_at']
    list_filter = ['country']
    search_fields = ['name', 'name_normalized', 'city', 'insee']
    readonly_fields = ['id', 'name_normalized', 'datatourisme_uuid', 'created_by', 'created_at', 'updated_at']
    ordering = ['name_normalized']


@admin.register(Performance)
class PerformanceAdmin(admin.ModelAdmin):
    list_display = ['work', 'venue', 'starts_on', 'starts_at', 'canceled', 'created_by']
    list_filter = ['canceled']
    search_fields = ['work__title', 'venue__name', 'venue__city']
    raw_id_fields = ['work', 'venue']
    readonly_fields = ['created_by', 'created_at']
    list_select_related = ['work', 'venue', 'created_by']


@admin.register(NameSuggestion)
class NameSuggestionAdmin(admin.ModelAdmin):
    """OEU-16: hide a name so that it is never suggested again; it stays hidden through
    saves and recounts. The name itself is corrected in the show (report `wrong_info`)."""

    list_display = ['name', 'role', 'uses', 'hidden']
    list_filter = ['role', 'hidden']
    list_editable = ['hidden']
    search_fields = ['name', 'name_normalized']
    readonly_fields = ['role', 'name', 'name_normalized', 'uses']
    ordering = ['role', 'name_normalized']
    actions = ['hide', 'show']

    def has_add_permission(self, request):
        return False  # fed by the shows only

    @admin.action(description=_('Hide the selected names'))
    def hide(self, request, queryset):
        queryset.update(hidden=True)

    @admin.action(description=_('Show the selected names again'))
    def show(self, request, queryset):
        queryset.update(hidden=False)
