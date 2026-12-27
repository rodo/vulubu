"""Figures of the admin app (ADM-1 to 6): counts only, never the content of an entry.

Computed by SQL aggregation and cached 5 minutes (specifications.md § 6.4).
"""
from datetime import date, timedelta

from django.contrib.auth import get_user_model
from django.core.cache import cache
from django.conf import settings
from django.db.models import Avg, Count, Q
from procrastinate.contrib.django.models import ProcrastinateJob
from django.db.models.functions import TruncDate, TruncWeek
from django.utils import timezone

from accounts.models import Profile, Visibility
from catalog.models import Artwork, ArtworkStatus, Work, WorkType
from entries.models import Entry, Status
from social.visibility import shared_entries

from .models import LoginVersion

PERIODS = {'7d': 7, '30d': 30, '365d': 365}
CACHE_SECONDS = 300
TOP_WORKS = 5
JOB_STATES = ('todo', 'doing', 'failed')
ARTWORK_LIST_LIMIT = 100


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
        'top_works': top_works(start_day, today),
        'versions': login_versions(start_day, today),
        'queues': queues(),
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


def top_works(start_day: date, today: date) -> dict:
    """ADM-4: per type, the works most finished in the period (every entry, as a count) and the
    best rated ones (shared entries only, with the community threshold, like SOC-5)."""
    finished = Entry.objects.filter(deleted_at__isnull=True, status=Status.FINISHED,
                                    finished_on__gte=start_day, finished_on__lte=today)
    shared = shared_entries().filter(status=Status.FINISHED, finished_on__gte=start_day, finished_on__lte=today)
    result = {}
    for work_type in WorkType.values:
        most = list(finished.filter(work_type=work_type).values('work_id', 'work__title')
                    .annotate(count=Count('id')).order_by('-count', 'work__title')[:TOP_WORKS])
        best = list(shared.filter(work_type=work_type, rating_objective__isnull=False)
                    .values('work_id', 'work__title')
                    .annotate(count=Count('id'), average=Avg('rating_objective'))
                    .filter(count__gte=settings.RANKINGS_MIN_ENTRIES)
                    .order_by('-average', '-count', 'work__title')[:TOP_WORKS])
        result[work_type] = {
            'most_finished': [{'work_id': str(r['work_id']), 'title': r['work__title'], 'count': r['count']}
                              for r in most],
            'best_rated': [{'work_id': str(r['work_id']), 'title': r['work__title'], 'count': r['count'],
                            'rating_objective_avg': round(r['average'], 1)} for r in best],
        }
    return result


def login_versions(start_day: date, today: date) -> dict:
    """#37: logins of the release app in the period, by Android SDK and by app version,
    most frequent first; `null` is a value the app did not send or sent malformed."""
    logins = LoginVersion.objects.filter(day__gte=start_day, day__lte=today)

    def by(field):
        rows = logins.values(field).annotate(n=Count('id')).order_by('-n', field)
        return [{'value': row[field], 'count': row['n']} for row in rows]

    return {'logins': logins.count(), 'android_sdk': by('android_sdk'), 'app_version': by('app_version')}


def queues() -> dict:
    """ADM-5: procrastinate jobs waiting, running and failed, per queue."""
    counts = {}
    rows = (ProcrastinateJob.objects.filter(status__in=JOB_STATES)
            .values('queue_name', 'status').annotate(n=Count('id')))
    for row in rows:
        counts.setdefault(row['queue_name'], {s: 0 for s in JOB_STATES})[row['status']] = row['n']
    for queue in ('default', 'artwork'):
        counts.setdefault(queue, {s: 0 for s in JOB_STATES})
    return counts


def missing_artwork(work_type: str | None, status: str | None):
    """ADM-3: the works whose artwork is missing or failed, most recently tried first."""
    statuses = [status] if status else [ArtworkStatus.ERROR, ArtworkStatus.NONE]
    qs = Artwork.objects.filter(status__in=statuses).select_related('work')
    if work_type:
        qs = qs.filter(work__type=work_type)
    return qs.order_by('-updated_at', 'work_id')[:ARTWORK_LIST_LIMIT]


def retry_artwork(work_id) -> bool:
    """ADM-3: fetch the artwork again, from the first provider of the chain."""
    from catalog.services import schedule_artwork

    updated = Artwork.objects.filter(work_id=work_id).exclude(status=ArtworkStatus.OK).update(
        status=ArtworkStatus.PENDING, attempts=0, last_error=None,
    )
    if updated:
        schedule_artwork(work_id)
        cache.delete_many([f'admin-stats:{p}' for p in PERIODS])
    return bool(updated)
