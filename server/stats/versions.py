"""#37: the versions sent by the release vulubu app when it logs in, kept anonymously."""
import re

from .models import APP_VERSION_PATTERN, MAX_ANDROID_SDK, LoginVersion

APP_HEADER = 'X-Vulubu-Version'
SDK_HEADER = 'X-Android-Sdk'


def parse_app_version(value: str | None) -> str | None:
    value = (value or '').strip()
    return value if re.fullmatch(APP_VERSION_PATTERN, value) else None


def parse_android_sdk(value: str | None) -> int | None:
    value = (value or '').strip()
    if not value.isascii() or not value.isdigit():
        return None
    sdk = int(value)
    return sdk if 1 <= sdk <= MAX_ANDROID_SDK else None


def record_login(request) -> LoginVersion | None:
    """One row per successful login. Only the release app sends the headers: a login without
    any of them (admin app, debug builds, versions before 0.7.10) is not counted. A malformed
    value is kept as unknown (NULL) and never refuses the login."""
    app, sdk = request.headers.get(APP_HEADER), request.headers.get(SDK_HEADER)
    if app is None and sdk is None:
        return None
    return LoginVersion.objects.create(app_version=parse_app_version(app), android_sdk=parse_android_sdk(sdk))
