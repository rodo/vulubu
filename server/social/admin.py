from django.contrib import admin
from django.utils import timezone
from django.utils.translation import gettext_lazy as _

from .models import Block, Follow, FriendRequest, Friendship, Recommendation, Report, ShareLink


@admin.register(Follow)
class FollowAdmin(admin.ModelAdmin):
    list_display = ['follower', 'followed', 'created_at']
    raw_id_fields = ['follower', 'followed']


@admin.register(Friendship)
class FriendshipAdmin(admin.ModelAdmin):
    list_display = ['user_a', 'user_b', 'created_at']
    raw_id_fields = ['user_a', 'user_b']


@admin.register(FriendRequest)
class FriendRequestAdmin(admin.ModelAdmin):
    list_display = ['sender', 'recipient', 'status', 'created_at', 'answered_at']
    list_filter = ['status']
    raw_id_fields = ['sender', 'recipient']


@admin.register(Block)
class BlockAdmin(admin.ModelAdmin):
    list_display = ['blocker', 'blocked', 'created_at']
    raw_id_fields = ['blocker', 'blocked']


@admin.register(Report)
class ReportAdmin(admin.ModelAdmin):
    """SOC-8: the moderators read the reported note or message and close the report."""

    list_display = ['created_at', 'reason', 'status', 'reporter', 'target_user', 'target_entry',
                    'target_recommendation', 'target_work']
    list_filter = ['status', 'reason']
    raw_id_fields = ['reporter', 'target_user', 'target_entry', 'target_recommendation', 'target_work']
    readonly_fields = ['reported_note', 'reported_message', 'created_at', 'resolved_at']
    actions = ['dismiss', 'mark_actioned']

    @admin.display(description=_('reported shared note'))
    def reported_note(self, report):
        return report.target_entry.shared_note if report.target_entry_id else ''

    @admin.display(description=_('reported recommendation message'))
    def reported_message(self, report):
        return report.target_recommendation.message if report.target_recommendation_id else ''

    def _close(self, queryset, status):
        return queryset.filter(status=Report.State.OPEN).update(status=status, resolved_at=timezone.now())

    @admin.action(description=_('Dismiss the selected reports'))
    def dismiss(self, request, queryset):
        self._close(queryset, Report.State.DISMISSED)

    @admin.action(description=_('Mark the selected reports as actioned'))
    def mark_actioned(self, request, queryset):
        self._close(queryset, Report.State.ACTIONED)


@admin.register(Recommendation)
class RecommendationAdmin(admin.ModelAdmin):
    """SOC-10: read-only, for moderation (a reported message)."""

    list_display = ['created_at', 'sender', 'recipient', 'work', 'status', 'answered_at']
    list_filter = ['status']
    raw_id_fields = ['sender', 'recipient', 'work']

    def has_add_permission(self, request):
        return False

    def has_change_permission(self, request, obj=None):
        return False


@admin.register(ShareLink)
class ShareLinkAdmin(admin.ModelAdmin):
    """Issue #126: public links; a moderator deletes one to take its page down."""

    list_display = ['token', 'sharer', 'work', 'created_at', 'expires_at']
    search_fields = ['token', 'sharer__profile__pseudo', 'work__title']
    raw_id_fields = ['sharer', 'work']
    readonly_fields = ['token', 'created_at']
