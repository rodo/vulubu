"""Uniform error format of the API (specifications.md § 5).

Every error body is `{"detail": "...", "code": "..."}`. Validation errors
also carry the per-field messages in `errors`.
"""
from django.core.exceptions import PermissionDenied
from django.http import Http404
from rest_framework import exceptions
from rest_framework.views import exception_handler


def _first_code(codes):
    if isinstance(codes, dict):
        for value in codes.values():
            return _first_code(value)
    if isinstance(codes, list) and codes:
        return _first_code(codes[0])
    return codes if isinstance(codes, str) else 'invalid'


def api_exception_handler(exc, context):
    # Same conversions as DRF's handler, done first so the code is known.
    if isinstance(exc, Http404):
        exc = exceptions.NotFound()
    elif isinstance(exc, PermissionDenied):
        exc = exceptions.PermissionDenied()
    response = exception_handler(exc, context)
    if response is None:
        return None

    if isinstance(exc, exceptions.ValidationError):
        response.data = {
            'detail': 'Invalid input.',
            'code': 'invalid',
            'errors': exc.detail,
        }
        if isinstance(exc.detail, dict) and list(exc.detail) == ['non_field_errors']:
            messages = exc.detail['non_field_errors']
            response.data['detail'] = str(messages[0])
            response.data['code'] = _first_code(exc.get_codes())
        return response

    if isinstance(exc, exceptions.APIException):
        detail = exc.detail
        if isinstance(detail, dict) and 'detail' in detail:
            # simplejwt puts its own dict in detail (detail, code, messages)
            response.data = {
                'detail': str(detail['detail']),
                'code': str(detail.get('code', exc.default_code)),
            }
        else:
            response.data = {
                'detail': str(detail),
                'code': _first_code(exc.get_codes()),
            }
    return response
