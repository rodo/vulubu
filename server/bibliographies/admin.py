from django.contrib import admin

from .models import Bibliography, BibliographyAuthor, BibliographyItem, BibliographyTag


class AuthorInline(admin.TabularInline):
    model = BibliographyAuthor
    raw_id_fields = ['user']
    readonly_fields = ['added_at']
    extra = 0


class ItemInline(admin.TabularInline):
    model = BibliographyItem
    raw_id_fields = ['work', 'added_by']
    readonly_fields = ['added_at']
    extra = 0


class TagInline(admin.TabularInline):
    model = BibliographyTag
    extra = 0


@admin.register(Bibliography)
class BibliographyAdmin(admin.ModelAdmin):
    list_display = ['title', 'visibility', 'created_by', 'updated_at']
    list_filter = ['visibility']
    search_fields = ['title', 'created_by__email']
    raw_id_fields = ['created_by']
    readonly_fields = ['created_at', 'updated_at']
    inlines = [AuthorInline, ItemInline, TagInline]
