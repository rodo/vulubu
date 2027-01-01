from django import forms
from django.contrib import admin
from django.contrib.auth.admin import UserAdmin as BaseUserAdmin
from django.utils.translation import gettext_lazy as _

from .models import Profile, SocialAccount, User


class ProfileForm(forms.ModelForm):
    class Meta:
        model = Profile
        fields = ['pseudo', 'bio', 'avatar', 'default_visibility', 'language', 'work_types', 'work_types_order']

    def clean_work_types(self):
        # Issue #146: an empty field means "not chosen yet" (null), never an empty choice.
        return self.cleaned_data.get('work_types') or None

    def clean_work_types_order(self):
        # Issue #166: empty is the catalogue's order (null).
        return self.cleaned_data.get('work_types_order') or None


class ProfileInline(admin.StackedInline):
    model = Profile
    form = ProfileForm
    can_delete = False
    fields = ['pseudo', 'bio', 'avatar', 'default_visibility', 'language', 'work_types', 'work_types_order',
              'last_seen_at']
    readonly_fields = ['last_seen_at']


class SocialAccountInline(admin.TabularInline):
    """CPT-5: the Google identity linked to the account; deleting it unlinks Google."""

    model = SocialAccount
    extra = 0
    fields = ['provider', 'subject', 'created_at']
    readonly_fields = ['provider', 'subject', 'created_at']

    def has_add_permission(self, request, obj=None):
        return False


@admin.register(User)
class UserAdmin(BaseUserAdmin):
    ordering = ['email']
    inlines = [ProfileInline, SocialAccountInline]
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
