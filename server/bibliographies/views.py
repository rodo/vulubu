"""Bibliographies API (specifications.md § 3.8 and § 5, issues #61 and #62)."""
import uuid

from django.utils.translation import gettext as _
from drf_spectacular.utils import OpenApiParameter, extend_schema
from rest_framework import status
from rest_framework.exceptions import APIException, NotFound, PermissionDenied, ValidationError
from rest_framework.response import Response
from rest_framework.views import APIView

from catalog.models import Work
from social.views import profile_or_404
from vulubu.client import knows, known_types

from . import services
from .models import Bibliography
from .serializers import (
    BibliographySerializer, BibliographySummarySerializer, BibliographyWriteSerializer, ItemCommentSerializer,
    ItemCreateSerializer, ItemOrderSerializer,
)


def summaries(request, queryset, work_id=None):
    rows = services.with_details(queryset, known_types(request)).order_by('-updated_at', '-pk')
    context = {'request': request, 'work_id': work_id}
    return Response(BibliographySummarySerializer(rows, many=True, context=context).data)


def detail_data(request, pk):
    bibliography = services.with_details(services.visible_bibliographies(request.user), known_types(request)).get(pk=pk)
    return BibliographySerializer(bibliography, context={'request': request}).data


def visible_or_404(request, pk):
    """A bibliography I may not see does not exist for me."""
    bibliography = services.visible_bibliographies(request.user).filter(pk=pk).first()
    if bibliography is None:
        raise NotFound()
    return bibliography


def editable_or_error(request, pk):
    bibliography = visible_or_404(request, pk)
    if not services.is_author(request.user, bibliography):
        raise PermissionDenied(_('Only its authors can change this bibliography.'), code='not_author')
    return bibliography


def known_work_or_404(request, work_id):
    """A work of a type the app knows (issue #17)."""
    work = Work.objects.filter(pk=work_id).first()
    if work is None or not knows(request, work.type):
        raise NotFound()
    return work


class BibliographyListView(APIView):
    """GET bibliographies/?work= (mine, most recently updated first; at most 100, so no pagination) and POST (create).

    With `work`, each bibliography tells whether it already contains this work (`contains_work`), for
    "Add to a bibliography" on the page of a work.
    """

    @extend_schema(parameters=[OpenApiParameter('work', uuid.UUID, description='adds `contains_work`')],
                   responses=BibliographySummarySerializer(many=True))
    def get(self, request):
        work_id = request.query_params.get('work')
        if work_id:
            try:
                work_id = uuid.UUID(work_id)
            except ValueError:
                raise NotFound() from None
            work_id = known_work_or_404(request, work_id).pk
        return summaries(request, services.mine(request.user), work_id or None)

    @extend_schema(request=BibliographyWriteSerializer, responses={201: BibliographySerializer})
    def post(self, request):
        serializer = BibliographyWriteSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        try:
            bibliography = services.create(request.user, dict(serializer.validated_data))
        except services.TooManyBibliographies:
            raise ValidationError(
                {'non_field_errors': [_('You have too many bibliographies: delete one to create another.')]},
                code='bibliography_limit') from None
        return Response(detail_data(request, bibliography.pk), status=status.HTTP_201_CREATED)


class BibliographyDetailView(APIView):
    """GET, PATCH (authors) and DELETE (creator, or any author once the creator is gone) bibliographies/{id}/.

    A bibliography I may not see does not exist for me (404).
    """

    @extend_schema(responses=BibliographySerializer)
    def get(self, request, pk):
        visible_or_404(request, pk)
        return Response(detail_data(request, pk))

    @extend_schema(request=BibliographyWriteSerializer, responses=BibliographySerializer)
    def patch(self, request, pk):
        bibliography = editable_or_error(request, pk)
        serializer = BibliographyWriteSerializer(data=request.data, partial=True)
        serializer.is_valid(raise_exception=True)
        services.update(bibliography, dict(serializer.validated_data))
        return Response(detail_data(request, pk))

    @extend_schema(responses={204: None})
    def delete(self, request, pk):
        bibliography = visible_or_404(request, pk)
        if not services.can_delete(request.user, bibliography):
            raise PermissionDenied(_('Only its creator can delete this bibliography.'), code='not_creator')
        bibliography.delete()
        return Response(status=status.HTTP_204_NO_CONTENT)


class UserBibliographiesView(APIView):
    """BIB-6: GET users/{pseudo}/bibliographies/ — the bibliographies of a user that I may see."""

    @extend_schema(responses=BibliographySummarySerializer(many=True))
    def get(self, request, pseudo):
        profile = profile_or_404(pseudo, request.user)
        return summaries(request, services.visible_bibliographies(request.user).filter(
            bibliographyauthor__user=profile.user))


# ── Works in a bibliography (BIB-3, issue #62) ────────────────────
# Every change answers with the whole bibliography, as GET bibliographies/{id}/.

class ItemListView(APIView):
    """POST bibliographies/{id}/items/ — append a work (authors only)."""

    @extend_schema(request=ItemCreateSerializer, responses={201: BibliographySerializer})
    def post(self, request, pk):
        bibliography = editable_or_error(request, pk)
        serializer = ItemCreateSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        data = serializer.validated_data
        work = Work.objects.filter(pk=data['work_id']).first()
        if work is None:
            raise ValidationError({'work_id': [_('Unknown work.')]}, code='unknown_work')
        try:
            services.add_item(request.user, bibliography, work, data['comment'])
        except services.AlreadyThere:
            raise Conflict(_('This work is already in the bibliography.'), code='already_there') from None
        except services.Full:
            raise ValidationError(
                {'non_field_errors': [_('A bibliography has at most %(max)d works.')
                                      % {'max': Bibliography.MAX_ITEMS}]},
                code='bibliography_full') from None
        return Response(detail_data(request, pk), status=status.HTTP_201_CREATED)


class ItemDetailView(APIView):
    """PATCH (comment) and DELETE bibliographies/{id}/items/{work_id}/ (authors only)."""

    @extend_schema(request=ItemCommentSerializer, responses=BibliographySerializer)
    def patch(self, request, pk, work_id):
        bibliography = editable_or_error(request, pk)
        serializer = ItemCommentSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        if not services.set_comment(bibliography, work_id, serializer.validated_data['comment']):
            raise NotFound()
        return Response(detail_data(request, pk))

    @extend_schema(responses=BibliographySerializer)
    def delete(self, request, pk, work_id):
        bibliography = editable_or_error(request, pk)
        if not services.remove_item(bibliography, work_id):
            raise NotFound()
        return Response(detail_data(request, pk))


class ItemOrderView(APIView):
    """PUT bibliographies/{id}/items/order/ — `{"work_ids": [...]}`, every work of the bibliography once."""

    @extend_schema(request=ItemOrderSerializer, responses=BibliographySerializer)
    def put(self, request, pk):
        bibliography = editable_or_error(request, pk)
        serializer = ItemOrderSerializer(data=request.data)
        serializer.is_valid(raise_exception=True)
        try:
            services.reorder(bibliography, serializer.validated_data['work_ids'])
        except services.OrderMismatch:
            raise ValidationError(
                {'work_ids': [_('List every work of the bibliography exactly once.')]},
                code='order_mismatch') from None
        return Response(detail_data(request, pk))


class Conflict(APIException):
    status_code = status.HTTP_409_CONFLICT
    default_detail = 'Conflict.'
    default_code = 'conflict'
