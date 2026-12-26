from django.contrib import admin
from django.contrib.auth.admin import UserAdmin as BaseUserAdmin
from django.utils.translation import gettext_lazy as _

from .models import Profile, User


class ProfileInline(admin.StackedInline):
    model = Profile
    can_delete = False
    fields = ['pseudo', 'bio', 'avatar', 'default_visibility', 'language', 'last_seen_at']
    readonly_fields = ['last_seen_at']


@admin.register(User)
class UserAdmin(BaseUserAdmin):
    ordering = ['email']
    inlines = [ProfileInline]
    list_display = ['email', 'is_staff', 'is_active', 'date_joined']
    search_fields = ['email', 'profile__pseudo']
    fieldsets = [
        (None, {'fields': ['email', 'password', 'email_verified_at']}),
        (_('Permissions'), {'fields': ['is_active', 'is_staff', 'is_superuser', 'groups', 'user_permissions']}),
        (_('Important dates'), {'fields': ['last_login', 'date_joined']}),
    ]
    add_fieldsets = [
        (None, {'classes': ['wide'], 'fields': ['email', 'password1', 'password2']}),
    ]
