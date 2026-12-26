"""Account workflows: registration, e-mail verification, password reset."""
import re

from django.conf import settings
from django.contrib.auth.tokens import default_token_generator
from django.core import signing
from django.db import transaction
from django.db.models import F
from django.template.loader import render_to_string
from django.utils import timezone, translation
from django.utils.encoding import force_bytes
from django.utils.http import urlsafe_base64_encode
from django.utils.translation import gettext as _

from vulubu import images

from .models import PSEUDO_REGEX, Profile, User

VERIFY_EMAIL_SALT = 'accounts.verify-email'


def normalize_email(email: str) -> str:
    """E-mail addresses are stored and compared in lower case."""
    return email.strip().lower()


def site_url(path: str) -> str:
    return images.site_url(path)


# ── E-mails ────────────────────────────────────────────────────────

def _send(user: User, template: str, subject: str, context: dict) -> None:
    """Render the e-mail in the user's language and send it after commit."""
    from .tasks import send_email

    language = getattr(getattr(user, 'profile', None), 'language', settings.LANGUAGE_CODE)
    with translation.override(language):
        body = render_to_string(template, {'user': user, **context})
        subject = str(subject)
    transaction.on_commit(lambda: send_email.defer(to=user.email, subject=subject, body=body))


def make_verification_token(user: User) -> str:
    return signing.dumps({'uid': user.pk, 'email': user.email}, salt=VERIFY_EMAIL_SALT)


def send_verification_email(user: User) -> None:
    token = make_verification_token(user)
    with translation.override(user.profile.language):
        subject = _('Confirm your e-mail address')
    _send(user, 'accounts/email/verify_email.txt', subject, {
        'link': site_url(f'/accounts/verify-email/{token}/'),
        'max_age_days': settings.EMAIL_VERIFICATION_MAX_AGE.days,
    })


def verify_email(token: str) -> User:
    """Mark the address of the token as verified; raise signing.BadSignature."""
    data = signing.loads(
        token, salt=VERIFY_EMAIL_SALT,
        max_age=settings.EMAIL_VERIFICATION_MAX_AGE.total_seconds(),
    )
    user = User.objects.get(pk=data['uid'], email=data['email'])
    if user.email_verified_at is None:
        user.email_verified_at = timezone.now()
        user.save(update_fields=['email_verified_at'])
    return user


def send_password_reset_email(user: User) -> None:
    uid = urlsafe_base64_encode(force_bytes(user.pk))
    token = default_token_generator.make_token(user)
    language = getattr(getattr(user, 'profile', None), 'language', settings.LANGUAGE_CODE)
    with translation.override(language):
        subject = _('Reset your password')
    _send(user, 'accounts/email/password_reset.txt', subject, {
        'link': site_url(f'/accounts/reset/{uid}/{token}/'),
    })


# ── Registration and profile ───────────────────────────────────────

@transaction.atomic
def register(email: str, password: str, pseudo: str, language: str) -> User:
    user = User.objects.create_user(normalize_email(email), password)
    Profile.objects.create(user=user, pseudo=pseudo, language=language)
    send_verification_email(user)
    return user


def ensure_profile(user: User) -> Profile:
    """Users created by `createsuperuser` have no profile yet: give them one."""
    try:
        return user.profile
    except Profile.DoesNotExist:
        pass
    base = re.sub(r'[^A-Za-z0-9_.-]', '', user.email.split('@')[0])[:24] or 'user'
    base = base.ljust(3, '_')
    pseudo, n = base, 1
    while Profile.objects.filter(pseudo__iexact=pseudo).exists():
        n += 1
        pseudo = f'{base}{n}'
    assert re.match(PSEUDO_REGEX, pseudo)
    profile = Profile.objects.create(user=user, pseudo=pseudo)
    user.profile = profile
    return profile


def set_avatar(profile: Profile, data: bytes) -> Profile:
    """Store a re-encoded square avatar; raise images.InvalidImage."""
    image = images.open_image(data)
    encoded, _w, _h = images.reencode(image, settings.AVATAR_SIZE, square=True)
    profile.avatar = images.store(f'avatars/{images.sha256(encoded)}.webp', encoded)
    profile.save(update_fields=['avatar', 'updated_at'])
    return profile


# ── RGPD (CPT-6) ───────────────────────────────────────────────────

def export_data(user: User) -> dict:
    """Everything the user wrote, as JSON (deleted entries excluded)."""
    from entries.models import Entry
    from social.models import Follow

    profile = ensure_profile(user)
    entries = (Entry.objects.filter(user=user, deleted_at__isnull=True)
               .select_related('work').prefetch_related('tags').order_by(F('finished_on').asc(nulls_last=True), 'created_at'))
    return {
        'exported_at': timezone.now().isoformat(),
        'account': {
            'email': user.email,
            'date_joined': user.date_joined.isoformat(),
            'pseudo': profile.pseudo,
            'bio': profile.bio,
            'avatar_url': images.media_url(profile.avatar),
            'default_visibility': profile.default_visibility,
            'language': profile.language,
        },
        'entries': [
            {
                'id': str(e.pk),
                'work': {'id': str(e.work_id), 'type': e.work.type, 'title': e.work.title, 'year': e.work.year},
                'finished_on': e.finished_on.isoformat() if e.finished_on else None,
                'status': e.status,
                'rating_objective': e.rating_objective,
                'rating_personal': e.rating_personal,
                'review': e.review,
                'shared_note': e.shared_note,
                'quote': e.quote,
                'visibility': e.visibility,
                'book_format': e.book_format,
                'medium': e.medium,
                'language_version': e.language_version,
                'seasons_watched': e.seasons_watched,
                'top_rank': e.top_rank,
                'tags': sorted((t.label for t in e.tags.all()), key=str.lower),
                'created_at': e.created_at.isoformat(),
                'updated_at': e.updated_at.isoformat(),
            }
            for e in entries
        ],
        'following': sorted(Follow.objects.filter(follower=user).values_list('followed__profile__pseudo', flat=True)),
        'followers': sorted(Follow.objects.filter(followed=user).values_list('follower__profile__pseudo', flat=True)),
    }


def delete_account(user: User) -> None:
    """Delete the account and everything personal (specifications.md § 7).

    Entries, tags, follows and the profile go with the user (ON DELETE CASCADE);
    works of the shared catalogue stay, without `created_by`.
    """
    from rest_framework_simplejwt.token_blacklist.models import BlacklistedToken, OutstandingToken

    avatar = getattr(getattr(user, 'profile', None), 'avatar', None)
    with transaction.atomic():
        for token in OutstandingToken.objects.filter(user=user):
            BlacklistedToken.objects.get_or_create(token=token)
        user.delete()
        if avatar and not Profile.objects.filter(avatar=avatar).exists():
            transaction.on_commit(lambda: images.delete(avatar))
