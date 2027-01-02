"""Account workflows: registration, Google sign-in, e-mail verification, password reset."""
import re

from django.conf import settings
from django.contrib.auth.tokens import default_token_generator
from django.core import signing
from django.db import transaction
from django.db.models import F, Prefetch, Q
from django.db.models.functions import Now
from django.template.loader import render_to_string
from django.utils import timezone, translation
from django.utils.encoding import force_bytes
from django.utils.http import urlsafe_base64_encode
from django.utils.translation import gettext as _
from google.auth import exceptions as google_exceptions
from google.auth.transport import requests as google_requests
from google.oauth2 import id_token as google_id_token

from vulubu import images

from .models import PSEUDO_REGEX, Profile, SocialAccount, User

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


# ── Google sign-in (CPT-5) ─────────────────────────────────────────

class GoogleSignInError(Exception):
    """`code` is the API error code: google_disabled, invalid_google_token,
    google_email_not_verified, google_account_mismatch, pseudo_required, account_disabled."""

    def __init__(self, code: str):
        super().__init__(code)
        self.code = code


def verify_google_id_token(token: str) -> dict:
    """Check the ID token the app got from Credential Manager: Google's signature,
    issuer, expiry and audience (our Web client ID), then a verified e-mail address."""
    client_id = settings.GOOGLE_OAUTH_CLIENT_ID
    if not client_id:
        raise GoogleSignInError('google_disabled')
    try:
        claims = google_id_token.verify_oauth2_token(token, google_requests.Request(), client_id)
    except (ValueError, google_exceptions.GoogleAuthError):
        raise GoogleSignInError('invalid_google_token') from None
    if not claims.get('sub') or not claims.get('email') or claims.get('email_verified') not in (True, 'true'):
        raise GoogleSignInError('google_email_not_verified')
    return claims


@transaction.atomic
def google_sign_in(claims: dict, pseudo: str | None = None, language: str = 'fr') -> tuple[User, bool]:
    """The account of this Google identity, linked or created; `True` when created.

    - A known identity (`sub`) logs in to its account, even if the Google address changed.
    - Otherwise an account with the same address is linked: Google vouches for the address.
      If that address was never verified here, whoever registered it may not own it, so
      its password is removed (the owner can set one with "forgot password").
    - Otherwise an account is created, which needs a pseudo: without one, `pseudo_required`.
    """
    subject = str(claims['sub'])
    email = normalize_email(claims['email'])
    social = (SocialAccount.objects.select_related('user')
              .filter(provider=SocialAccount.Provider.GOOGLE, subject=subject).first())
    created = False
    if social is not None:
        user = social.user
    else:
        user = User.objects.select_for_update().filter(email__iexact=email).first()
        if user is not None:
            if user.social_accounts.filter(provider=SocialAccount.Provider.GOOGLE).exists():
                raise GoogleSignInError('google_account_mismatch')
            if user.email_verified_at is None:
                user.set_unusable_password()
                user.email_verified_at = timezone.now()
                user.save(update_fields=['password', 'email_verified_at'])
        else:
            if not pseudo:
                raise GoogleSignInError('pseudo_required')
            user = User.objects.create_user(email, None, email_verified_at=timezone.now())
            Profile.objects.create(user=user, pseudo=pseudo, language=language)
            created = True
        SocialAccount.objects.create(user=user, provider=SocialAccount.Provider.GOOGLE, subject=subject)
    if not user.is_active:
        raise GoogleSignInError('account_disabled')
    return user, created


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
    from bibliographies.models import Bibliography, BibliographyAuthor, BibliographyItem
    from entries.models import Entry, Loan
    from social.models import Follow, FriendRequest, Friendship, ShareLink

    profile = ensure_profile(user)
    bibliographies = (Bibliography.objects.filter(bibliographyauthor__user=user).order_by('created_at', 'pk')
                      .prefetch_related('tags', Prefetch('items', BibliographyItem.objects.select_related(
                          'work', 'work__video_details').order_by('position')),
                          Prefetch('bibliographyauthor_set', BibliographyAuthor.objects.select_related(
                              'user__profile').order_by('added_at'))))
    entries = (Entry.objects.filter(user=user, deleted_at__isnull=True)
               .select_related('work', 'work__video_details', 'performance__venue')
               .prefetch_related('tags', Prefetch('loans', Loan.objects.select_related('borrower__profile')
                                                  .order_by('lent_on', 'created_at')))
               .order_by(F('finished_on').asc(nulls_last=True), 'created_at'))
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
            'work_types': profile.work_types,  # issue #146; null until chosen
            'work_types_order': profile.work_types_order,  # issue #166; null: the catalogue's order
        },
        'entries': [
            {
                'id': str(e.pk),
                'work': {'id': str(e.work_id), 'type': e.work.type, 'title': e.work.title, 'year': e.work.year,
                         # Issue #17: a video is found again by its URL.
                         **({'url': e.work.video_details.url} if e.work.type == 'video' else {})},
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
                # Decision 33: the performance of a show, readable without the catalogue.
                'performance': ({'id': str(e.performance_id), 'venue': e.performance.venue.name,
                                 'starts_on': e.performance.starts_on.isoformat() if e.performance.starts_on else None}
                                if e.performance_id else None),
                'top_rank': e.top_rank,
                'tags': sorted((t.label for t in e.tags.all()), key=str.lower),
                # FIC-8: my loans of this book; the borrower's pseudo, null once their account is deleted.
                'loans': [{
                    'borrower': loan.borrower.profile.pseudo if loan.borrower else None,
                    'lent_on': loan.lent_on.isoformat(),
                    'returned_on': loan.returned_on.isoformat() if loan.returned_on else None,
                } for loan in e.loans.all()],
                'created_at': e.created_at.isoformat(),
                'updated_at': e.updated_at.isoformat(),
            }
            for e in entries
        ],
        # Issue #170: the books lent to me; the lender's pseudo, null once their account is deleted.
        'borrowed': [{
            'work': {'id': str(loan.work_id), 'title': loan.work.title, 'year': loan.work.year},
            'lender': loan.entry.user.profile.pseudo if loan.entry_id else None,
            'lent_on': loan.lent_on.isoformat(),
            'returned_on': loan.returned_on.isoformat() if loan.returned_on else None,
        } for loan in Loan.objects.filter(borrower=user).select_related('work', 'entry__user__profile')
            .order_by('lent_on', 'created_at')],
        'bibliographies': [
            {
                'id': b.pk,
                'title': b.title,
                'public_note': b.public_note,
                'private_note': b.private_note,
                'visibility': b.visibility,
                'tags': sorted((t.label for t in b.tags.all()), key=str.lower),
                'authors': [a.user.profile.pseudo for a in b.bibliographyauthor_set.all()
                            if getattr(a.user, 'profile', None)],
                'works': [
                    {'id': str(i.work_id), 'type': i.work.type, 'title': i.work.title, 'year': i.work.year,
                     **({'url': i.work.video_details.url} if i.work.type == 'video' else {}),
                     'comment': i.comment}
                    for i in b.items.all()
                ],
                'created_at': b.created_at.isoformat(),
                'updated_at': b.updated_at.isoformat(),
            }
            for b in bibliographies
        ],
        'following': sorted(Follow.objects.filter(follower=user).values_list('followed__profile__pseudo', flat=True)),
        'followers': sorted(Follow.objects.filter(followed=user).values_list('follower__profile__pseudo', flat=True)),
        # SOC-11: friends, and the requests not answered yet (a declined one is the other's data).
        'friends': sorted(
            [f.user_b.profile.pseudo if f.user_a_id == user.pk else f.user_a.profile.pseudo
             for f in Friendship.objects.filter(Q(user_a=user) | Q(user_b=user))
             .select_related('user_a__profile', 'user_b__profile')], key=str.lower),
        'friend_requests_sent': sorted(FriendRequest.objects.filter(sender=user, status='pending')
                                       .values_list('recipient__profile__pseudo', flat=True)),
        'friend_requests_received': sorted(FriendRequest.objects.filter(recipient=user, status='pending')
                                           .values_list('sender__profile__pseudo', flat=True)),
        # Issue #126: the share links not purged yet.
        # Issue #139: the films and series I watched, and where.
        'viewings': [
            {'id': str(v.pk), 'work': {'id': str(v.work_id), 'type': v.work.type, 'title': v.work.title},
             'platform': v.platform, 'created_at': v.created_at.isoformat()}
            for v in user.viewings.select_related('work').order_by('created_at', 'id')
        ],
        'share_links': [
            {'url': site_url(f'/s/{s.token}/'), 'work_id': str(s.work_id), 'title': s.work.title,
             'shared_note': s.shared_note, 'rating_personal': s.rating_personal,
             'created_at': s.created_at.isoformat(), 'expires_at': s.expires_at.isoformat()}
            for s in ShareLink.objects.filter(sharer=user).select_related('work').order_by('created_at')
        ],
    }


def delete_account(user: User) -> None:
    """Delete the account and everything personal (specifications.md § 7).

    Entries, tags, follows and the profile go with the user (ON DELETE CASCADE);
    works of the shared catalogue stay, without `created_by`. My loans to a friend leave my
    entries and stay for the borrower, from "a deleted account" (issue #170); a loan nobody
    sees any more (its other side gone too) goes.
    """
    from rest_framework_simplejwt.token_blacklist.models import BlacklistedToken, OutstandingToken

    from entries.models import Loan

    avatar = getattr(getattr(user, 'profile', None), 'avatar', None)
    with transaction.atomic():
        for token in OutstandingToken.objects.filter(user=user):
            BlacklistedToken.objects.get_or_create(token=token)
        Loan.objects.filter(Q(entry__user=user, borrower__isnull=True) | Q(borrower=user, entry__isnull=True)).delete()
        Loan.objects.filter(entry__user=user).update(entry=None, updated_at=Now())
        user.delete()
        if avatar and not Profile.objects.filter(avatar=avatar).exists():
            transaction.on_commit(lambda: images.delete(avatar))
