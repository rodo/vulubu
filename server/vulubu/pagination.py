"""Cursor pagination on (created_at, id), newest first (feed, user pages, reviews).

The cursor is opaque for the app: `next` of a page is passed back as `cursor`.
"""
import base64

from django.db.models import Q
from django.utils.dateparse import parse_datetime
from django.utils.translation import gettext as _
from rest_framework.exceptions import ValidationError

PAGE_SIZE = 20


def encode(row) -> str:
    return base64.urlsafe_b64encode(f'{row.created_at.isoformat()}|{row.pk}'.encode()).decode()


def decode(value: str):
    try:
        created_at, pk = base64.urlsafe_b64decode(value.encode()).decode().split('|')
        parsed = parse_datetime(created_at)
        if parsed is None:
            raise ValueError(created_at)
        return parsed, pk
    except (ValueError, UnicodeDecodeError):
        raise ValidationError({'cursor': [_('Invalid cursor.')]}, code='invalid_cursor') from None


def page(queryset, cursor: str | None, size: int = PAGE_SIZE):
    """One page of `queryset`, newest first; returns (rows, next cursor or None)."""
    if cursor:
        created_at, pk = decode(cursor)
        queryset = queryset.filter(Q(created_at__lt=created_at) | Q(created_at=created_at, pk__lt=pk))
    rows = list(queryset.order_by('-created_at', '-pk')[:size + 1])
    has_more = len(rows) > size
    rows = rows[:size]
    return rows, (encode(rows[-1]) if has_more else None)
