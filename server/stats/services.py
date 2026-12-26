"""Figures of the admin app (ADM-1, ADM-2): counts only, never the content of an entry.

Computed by SQL aggregation and cached 5 minutes (specifications.md § 6.4).
"""
from datetime import date, timedelta

from django.contrib.auth import get_user_model
from django.core.cache import cache
from django.db.models import Count, Q
from django.db.models.functions import TruncDate, TruncWeek
from django.utils import timezone

from accounts.models import Profile, Visibility
from catalog.models import Artwork, ArtworkStatus, Work, WorkType
from entries.models import Entry

PERIODS = {'7d': 7, '30d': 30, '365d': 365}
CACHE_SECONDS = 300


def stats(period: str) -> dict:
    key = f'admin-stats:{period}'
    data = cache.get(key)
    if data is None:
        data = compute(period)
        cache.set(key, data, CACHE_SECONDS)
    return data


def _by_type(rows, key='work_type') -> dict:
    counts = {t: 0 for t in WorkType.values}
    for row in rows:
        counts[row[key]] = row['n']
    return counts


def compute(period: str, today: date | None = None) -> dict:
    days = PERIODS[period]
    today = today or timezone.localdate()
    start_day = today - timedelta(days=days - 1)
    start = timezone.make_aware(timezone.datetime.combine(start_day, timezone.datetime.min.time()))
    users = get_user_model().objects.filter(is_active=True)
    live_entries = Entry.objects.filter(deleted_at__isnull=True)

    # Entries created per day (per week over a year), by type, zeros included.
    weekly = days > 31
    trunc = TruncWeek if weekly else TruncDate
    rows = (live_entries.filter(created_at__gte=start)
            .annotate(bucket=trunc('created_at')).values('bucket', 'work_type').annotate(n=Count('id')))
    step = timedelta(weeks=1) if weekly else timedelta(days=1)
    first = start_day - timedelta(days=start_day.weekday()) if weekly else start_day
    buckets = {}
    day = first
    while day <= today:
        buckets[day] = {t: 0 for t in WorkType.values}
        day += step
    for row in rows:
        bucket = row['bucket']
        bucket = bucket.date() if hasattr(bucket, 'date') else bucket
        buckets.setdefault(bucket, {t: 0 for t in WorkType.values})[row['work_type']] = row['n']

    artwork_rows = Artwork.objects.values('work__type', 'status').annotate(n=Count('work_id'))
    artwork = {t: {s: 0 for s in ArtworkStatus.values} for t in WorkType.values}
    for row in artwork_rows:
        artwork[row['work__type']][row['status']] = row['n']

    by_source = {}
    for row in Artwork.objects.values('work__source', 'status').annotate(n=Count('work_id')):
        figures = by_source.setdefault(row['work__source'], {s: 0 for s in ArtworkStatus.values})
        figures[row['status']] = row['n']
    for figures in by_source.values():
        done = figures[ArtworkStatus.OK] + figures[ArtworkStatus.NONE] + figures[ArtworkStatus.ERROR]
        figures['success_rate'] = round(figures[ArtworkStatus.OK] / done, 3) if done else None
    served_by = dict(Artwork.objects.filter(status=ArtworkStatus.OK, provider__isnull=False)
                     .values_list('provider').annotate(n=Count('work_id')))

    return {
        'period': period,
        'start': start_day.isoformat(),
        'end': today.isoformat(),
        'users': {
            'total': users.count(),
            'new': users.filter(date_joined__gte=start).count(),
            'active': Profile.objects.filter(user__is_active=True, last_seen_at__gte=start).count(),
        },
        'entries': {
            'total': _by_type(live_entries.values('work_type').annotate(n=Count('id'))),
            'created': _by_type(live_entries.filter(created_at__gte=start).values('work_type').annotate(n=Count('id'))),
            'bucket': 'week' if weekly else 'day',
            'series': [{'date': d.isoformat(), **counts} for d, counts in sorted(buckets.items())],
            'by_visibility': {
                v: live_entries.filter(visibility=v).count() for v in Visibility.values
            },
        },
        'works': _by_type(Work.objects.values('type').annotate(n=Count('id')), key='type'),
        'artwork': {
            'by_type': artwork,
            'by_source': by_source,
            'served_by': served_by,
        },
    }
