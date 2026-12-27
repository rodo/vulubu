"""Community rankings (SOC-5), one type at a time: never a book against a film.

Only shared entries count (followers or public, of active accounts), and only
the finished ones with an end date in the period. A work is listed once it has
`RANKINGS_MIN_ENTRIES` such entries; an average only counts the entries that
have the rating (specifications.md § 3.5, docs/data-model.md § 6.1).
"""
from datetime import date, timedelta

from django.conf import settings
from django.core.cache import cache
from django.db.models import Avg, Count, F
from django.utils import timezone

from catalog.models import Work, work_prefetch, work_related
from entries.models import Status

from .visibility import shared_entries

PERIODS = {'month': 30, 'year': 365, 'all': None}  # rolling windows, in days
ORDERS = ('objective', 'personal', 'count')
LIMIT = 50
CACHE_SECONDS = 600
WORK_RELATED = work_related()


def rankings(work_type: str, period: str, by: str) -> list[dict]:
    key = f'rankings:{work_type}:{period}:{by}'
    rows = cache.get(key)
    if rows is None:
        rows = compute(work_type, period, by)
        cache.set(key, rows, CACHE_SECONDS)
    works = Work.objects.select_related(*WORK_RELATED).prefetch_related(work_prefetch()).in_bulk([row['work_id'] for row in rows])
    return [{**row, 'work': works[row['work_id']]} for row in rows if row['work_id'] in works]


def compute(work_type: str, period: str, by: str, today: date | None = None) -> list[dict]:
    entries = shared_entries().filter(work_type=work_type, status=Status.FINISHED, finished_on__isnull=False)
    days = PERIODS[period]
    if days:
        entries = entries.filter(finished_on__gt=(today or timezone.localdate()) - timedelta(days=days))
    rows = (entries.values('work_id')
            .annotate(count=Count('id'), objective=Avg('rating_objective'), personal=Avg('rating_personal'))
            .filter(count__gte=settings.RANKINGS_MIN_ENTRIES))
    if by == 'count':
        rows = rows.order_by('-count', F('personal').desc(nulls_last=True), 'work_id')
    else:
        # A work nobody rated on this measure has no place in its ranking.
        rows = rows.filter(**{f'{by}__isnull': False}).order_by(f'-{by}', '-count', 'work_id')
    return [
        {
            'work_id': row['work_id'],
            'count': row['count'],
            'rating_objective_avg': round(row['objective'], 1) if row['objective'] is not None else None,
            'rating_personal_avg': round(row['personal'], 1) if row['personal'] is not None else None,
        }
        for row in rows[:LIMIT]
    ]
