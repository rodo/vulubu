"""Bibliographies API (specifications.md § 3.8 and § 5, issue #61)."""
from django.utils.translation import gettext as _
from drf_spectacular.utils import extend_schema
from rest_framework import status
from rest_framework.exceptions import NotFound, PermissionDenied, ValidationError
from rest_framework.response import Response
from rest_framework.views import APIView

from social.views import profile_or_404
from vulubu.client import known_types

from . import services
from .serializers import BibliographySerializer, BibliographySummarySerializer, BibliographyWriteSerializer


def summaries(request, queryset):
    rows = services.with_details(queryset, known_types(request)).order_by('-updated_at', '-pk')
    return Response(BibliographySummarySerializer(rows, many=True, context={'request': request}).data)


class BibliographyListView(APIView):
    """GET bibliographies/ (mine, most recently updated first; at most 100, so no pagination) and POST (create)."""

    @extend_schema(responses=BibliographySummarySerializer(many=True))
    def get(self, request):
        return summaries(request, services.mine(request.user))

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
        return Response(self.detail(request, bibliography.pk), status=status.HTTP_201_CREATED)

    @staticmethod
    def detail(request, pk):
        bibliography = services.with_details(services.visible_bibliographies(request.user), known_types(request)).get(pk=pk)
        return BibliographySerializer(bibliography, context={'request': request}).data


class BibliographyDetailView(APIView):
    """GET, PATCH (authors) and DELETE (creator, or any author once the creator is gone) bibliographies/{id}/.

    A bibliography I may not see does not exist for me (404).
    """

    def visible(self, request, pk):
        bibliography = services.visible_bibliographies(request.user).filter(pk=pk).first()
        if bibliography is None:
            raise NotFound()
        return bibliography

    @extend_schema(responses=BibliographySerializer)
    def get(self, request, pk):
        self.visible(request, pk)
        return Response(BibliographyListView.detail(request, pk))

    @extend_schema(request=BibliographyWriteSerializer, responses=BibliographySerializer)
    def patch(self, request, pk):
        bibliography = self.visible(request, pk)
        if not services.is_author(request.user, bibliography):
            raise PermissionDenied(_('Only its authors can change this bibliography.'), code='not_author')
        serializer = BibliographyWriteSerializer(data=request.data, partial=True)
        serializer.is_valid(raise_exception=True)
        services.update(bibliography, dict(serializer.validated_data))
        return Response(BibliographyListView.detail(request, pk))

    @extend_schema(responses={204: None})
    def delete(self, request, pk):
        bibliography = self.visible(request, pk)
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
