"""Image checks and normalisation, shared by avatars and artwork.

Every stored image is re-encoded by Pillow: what reaches the disk is never
the bytes sent by a user or a provider (specifications.md § 7).
"""
import hashlib
import io

from django.conf import settings
from django.core.files.base import ContentFile
from django.core.files.storage import default_storage
from PIL import Image, ImageOps, UnidentifiedImageError

ACCEPTED_FORMATS = {'JPEG', 'PNG', 'WEBP', 'GIF'}
# Refuse decompression bombs well before Pillow's own limit.
MAX_PIXELS = 40_000_000


class InvalidImage(ValueError):
    """The bytes are not an image we accept."""


def open_image(data: bytes) -> Image.Image:
    """Open and check an image; raise InvalidImage if it is not acceptable."""
    try:
        with Image.open(io.BytesIO(data)) as probe:
            probe.verify()
        image = Image.open(io.BytesIO(data))
    except (UnidentifiedImageError, OSError, SyntaxError, Image.DecompressionBombError) as exc:
        raise InvalidImage('not a readable image') from exc
    if image.format not in ACCEPTED_FORMATS:
        raise InvalidImage(f'unsupported image format: {image.format}')
    if image.width < 2 or image.height < 2:
        raise InvalidImage('image too small')
    if image.width * image.height > MAX_PIXELS:
        raise InvalidImage('image too large')
    return image


def reencode(image: Image.Image, max_width: int, square: bool = False) -> tuple[bytes, int, int]:
    """Re-encode to WebP, at most `max_width` wide (or a centred square)."""
    image = ImageOps.exif_transpose(image)
    if image.mode not in ('RGB', 'RGBA'):
        image = image.convert('RGBA' if 'transparency' in image.info else 'RGB')
    if square:
        image = ImageOps.fit(image, (max_width, max_width), Image.Resampling.LANCZOS)
    elif image.width > max_width:
        height = round(image.height * max_width / image.width)
        image = image.resize((max_width, height), Image.Resampling.LANCZOS)
    out = io.BytesIO()
    image.save(out, format='WEBP', quality=85, method=4)
    return out.getvalue(), image.width, image.height


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def store(relative_path: str, data: bytes) -> str:
    """Store `data` under MEDIA_ROOT; content-addressed names make it idempotent."""
    if not default_storage.exists(relative_path):
        default_storage.save(relative_path, ContentFile(data))
    return relative_path


def delete(relative_path: str) -> None:
    if relative_path and default_storage.exists(relative_path):
        default_storage.delete(relative_path)


def site_url(path: str) -> str:
    """Absolute URL on the site, built from SITE_URL (never hard-coded)."""
    return settings.SITE_URL.rstrip('/') + path


def media_url(relative_path: str | None) -> str | None:
    """Absolute URL of a stored file; the name is a content hash, so it is immutable."""
    if not relative_path:
        return None
    return site_url(settings.MEDIA_URL.rstrip('/') + '/' + relative_path)
