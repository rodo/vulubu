from django.contrib import admin

from .models import Entry, Tag


@admin.register(Entry)
class EntryAdmin(admin.ModelAdmin):
    list_display = ['id', 'user', 'work', 'work_type', 'finished_on', 'visibility', 'deleted_at']
    list_filter = ['work_type', 'visibility', 'status']
    search_fields = ['user__email', 'work__title']
    raw_id_fields = ['user', 'work']
    readonly_fields = ['created_at', 'updated_at']


@admin.register(Tag)
class TagAdmin(admin.ModelAdmin):
    list_display = ['label', 'user', 'created_at']
    search_fields = ['label', 'user__email']
    raw_id_fields = ['user']
