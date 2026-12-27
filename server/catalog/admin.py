from django.contrib import admin

from .models import Artwork, BookDetails, FilmDetails, LookupCache, SeriesDetails, VideoDetails, Work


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


class ArtworkInline(admin.StackedInline):
    model = Artwork
    can_delete = False
    readonly_fields = ['image', 'thumbnail', 'content_sha256', 'width', 'height', 'fetched_at', 'attempts']


INLINES = {'book': BookDetailsInline, 'film': FilmDetailsInline, 'series': SeriesDetailsInline,
           'video': VideoDetailsInline}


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
        return [INLINES[obj.type]] if obj.type == 'video' else [INLINES[obj.type], ArtworkInline]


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
