import base64
from datetime import datetime

from django.utils.dateparse import parse_datetime
from django.utils.translation import gettext as _
from drf_spectacular.utils import OpenApiParameter, extend_schema, inline_serializer
from rest_framework import serializers, status
from rest_framework.exceptions import NotFound, ValidationError
from rest_framework.response import Response
from rest_framework.views import APIView

from catalog.models import work_prefetch, work_related
from vulubu.client import knows, known_types

from . import services
from .models import Entry, Viewing, latest_viewing
from .serializers import (
    BorrowedLoanSerializer, EntrySerializer, EntryWriteSerializer, MyViewingSerializer, ViewingWriteSerializer,
)


def encode_after(entry) -> str:
    raw = f'{entry.updated_at.isoformat()}|{entry.pk}'
    return base64.urlsafe_b64encode(raw.encode()).decode()


def decode_after(value: str):
    try:
        updated_at, entry_id = base64.urlsafe_b64decode(value.encode()).decode().split('|')
        parsed = parse_datetime(updated_at)
        if parsed is None:
            raise ValueError(updated_at)
        return parsed, entry_id
    except (ValueError, UnicodeDecodeError):
        raise ValidationError({'after': [_('Invalid cursor.')]}, code='invalid_cursor') from None


class EntryListView(APIView):
    """GET entries/: my entries changed since a cursor, deletions included (FIC-6)."""

    @extend_schema(
        operation_id='entries_sync',
        parameters=[
            OpenApiParameter('since', datetime, description='`cursor` of the previous sync; omit for everything'),
            OpenApiParameter('after', str, description='`next` of the previous page of this sync'),
        ],
        responses=inline_serializer('EntrySyncPage', {
            'results': EntrySerializer(many=True),
            'cursor': serializers.DateTimeField(allow_null=True),
            'next': serializers.CharField(allow_null=True),
        }),
    )
    def get(self, request):
        since = after = None
        if request.query_params.get('after'):
            after = decode_after(request.query_params['after'])
        elif request.query_params.get('since'):
            since = parse_datetime(request.query_params['since'])
            if since is None or since.tzinfo is None:
                raise ValidationError({'since': [_('Invalid date and time.')]}, code='invalid')
        rows, has_more = services.sync_page(request.user, since=since, after=after, types=known_types(request))
        cursor = rows[-1].updated_at if rows else (request.query_params.get('since') or None)
        return Response({
            'results': EntrySerializer(rows, many=True).data,
            'cursor': cursor,
            'next': encode_after(rows[-1]) if has_more else None,
        })


class EntryDetailView(APIView):
    """GET, PUT (create or replace, idempotent) and DELETE (soft) of one of my entries."""

    def _mine(self, request, pk):
        entry = (Entry.objects.filter(pk=pk, user=request.user)
                 .select_related(*work_related('work__'))
                 .prefetch_related('tags', services.loan_prefetch(), work_prefetch('work__'))
                 .annotate(latest_viewing=latest_viewing(Viewing.objects)).first())
        if entry is None or not knows(request, entry.work_type):
            raise NotFound()
        return entry

    @extend_schema(responses=EntrySerializer)
    def get(self, request, pk):
        return Response(EntrySerializer(self._mine(request, pk)).data)

    @extend_schema(request=EntryWriteSerializer, responses={200: EntrySerializer, 201: EntrySerializer})
    def put(self, request, pk):
        serializer = EntryWriteSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        try:
            _entry, created = services.put_entry(request.user, pk, dict(serializer.validated_data))
        except services.NotYours:
            raise NotFound() from None  # never tell whether someone else's id exists
        return Response(EntrySerializer(self._mine(request, pk)).data,
                        status=status.HTTP_201_CREATED if created else status.HTTP_200_OK)

    @extend_schema(responses={204: None})
    def delete(self, request, pk):
        if not services.delete_entry(request.user, pk):
            raise NotFound()
        return Response(status=status.HTTP_204_NO_CONTENT)


class BorrowedBooksView(APIView):
    """GET me/borrowed/: the books my friends lent me (issue #170), current ones first."""

    @extend_schema(responses=BorrowedLoanSerializer(many=True))
    def get(self, request):
        return Response(BorrowedLoanSerializer(services.borrowed_loans(request.user), many=True).data)


class ViewingDetailView(APIView):
    """PUT (create or replace, idempotent) and DELETE of one of my viewings (issue #139)."""

    @extend_schema(request=ViewingWriteSerializer, responses={200: MyViewingSerializer, 201: MyViewingSerializer})
    def put(self, request, pk):
        serializer = ViewingWriteSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        if not knows(request, serializer.validated_data['work'].type):
            raise ValidationError({'work_id': [_('Unknown work.')]}, code='unknown_work')
        try:
            viewing, created = services.put_viewing(request.user, pk, serializer.validated_data)
        except services.NotYours:
            raise NotFound() from None  # never tell whether someone else's id exists
        return Response(MyViewingSerializer(viewing).data,
                        status=status.HTTP_201_CREATED if created else status.HTTP_200_OK)

    @extend_schema(responses={204: None})
    def delete(self, request, pk):
        if not services.delete_viewing(request.user, pk):
            raise NotFound()
        return Response(status=status.HTTP_204_NO_CONTENT)
