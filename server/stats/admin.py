from django.contrib import admin

from .models import LoginVersion


@admin.register(LoginVersion)
class LoginVersionAdmin(admin.ModelAdmin):
    """#37: read-only. The rows are written by the logins of the release app only."""

    list_display = ['day', 'app_version', 'android_sdk']
    list_filter = ['day', 'app_version', 'android_sdk']
    date_hierarchy = 'day'

    def has_add_permission(self, request):
        return False

    def has_change_permission(self, request, obj=None):
        return False
