from django.contrib import admin
from django.utils import timezone
from django.utils.translation import gettext_lazy as _

from .models import Block, Follow, Report


@admin.register(Follow)
class FollowAdmin(admin.ModelAdmin):
    list_display = ['follower', 'followed', 'created_at']
    raw_id_fields = ['follower', 'followed']


@admin.register(Block)
class BlockAdmin(admin.ModelAdmin):
    list_display = ['blocker', 'blocked', 'created_at']
    raw_id_fields = ['blocker', 'blocked']


@admin.register(Report)
class ReportAdmin(admin.ModelAdmin):
    """SOC-8: the moderators read the reported note and close the report."""

    list_display = ['created_at', 'reason', 'status', 'reporter', 'target_user', 'target_entry']
    list_filter = ['status', 'reason']
    raw_id_fields = ['reporter', 'target_user', 'target_entry']
    readonly_fields = ['reported_note', 'created_at', 'resolved_at']
    actions = ['dismiss', 'mark_actioned']

    @admin.display(description=_('reported shared note'))
    def reported_note(self, report):
        return report.target_entry.shared_note if report.target_entry_id else ''

    def _close(self, queryset, status):
        return queryset.filter(status=Report.State.OPEN).update(status=status, resolved_at=timezone.now())

    @admin.action(description=_('Dismiss the selected reports'))
    def dismiss(self, request, queryset):
        self._close(queryset, Report.State.DISMISSED)

    @admin.action(description=_('Mark the selected reports as actioned'))
    def mark_actioned(self, request, queryset):
        self._close(queryset, Report.State.ACTIONED)
