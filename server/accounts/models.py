from django.contrib.auth.models import AbstractUser, BaseUserManager
from django.contrib.postgres.fields import ArrayField
from django.db import models
from django.db.models.functions import Lower, Now
from django.utils.translation import gettext_lazy as _

from catalog.models import WorkType

import vulubu.db  # noqa: F401  (registers the `length` lookup)


class UserManager(BaseUserManager):
    """Users log in with their e-mail address: there is no username."""

    use_in_migrations = True

    def _create_user(self, email, password, **extra_fields):
        if not email:
            raise ValueError('The e-mail address is required.')
        email = self.normalize_email(email)
        user = self.model(email=email, **extra_fields)
        user.set_password(password)
        user.save(using=self._db)
        return user

    def create_user(self, email, password=None, **extra_fields):
        extra_fields.setdefault('is_staff', False)
        extra_fields.setdefault('is_superuser', False)
        return self._create_user(email, password, **extra_fields)

    def create_superuser(self, email, password=None, **extra_fields):
        extra_fields.setdefault('is_staff', True)
        extra_fields.setdefault('is_superuser', True)
        if extra_fields.get('is_staff') is not True:
            raise ValueError('A superuser must have is_staff=True.')
        if extra_fields.get('is_superuser') is not True:
            raise ValueError('A superuser must have is_superuser=True.')
        return self._create_user(email, password, **extra_fields)


class User(AbstractUser):
    """Account (docs/data-model.md § 3.1).

    `is_staff` gives access to the admin app and to the `admin/*` API routes.
    The public pseudo lives in the profile (added in lot L1).
    """

    username = None
    # unique=True is required by Django for USERNAME_FIELD; the lower(email)
    # constraint below also refuses the same address with another case.
    email = models.EmailField(_('e-mail address'), max_length=254, unique=True)
    email_verified_at = models.DateTimeField(_('e-mail verified at'), null=True, blank=True)

    USERNAME_FIELD = 'email'
    REQUIRED_FIELDS = []

    objects = UserManager()

    class Meta:
        verbose_name = _('user')
        verbose_name_plural = _('users')
        constraints = [
            models.UniqueConstraint(Lower('email'), name='accounts_user_email_lower_uniq'),
            models.CheckConstraint(
                condition=models.Q(email__regex=r'^[^@\s]+@[^@\s]+$'),
                name='accounts_user_email_format',
            ),
        ]
        indexes = [
            models.Index(fields=['date_joined'], name='accounts_user_date_joined_idx'),
        ]

    def __str__(self):
        return self.email


class Visibility(models.TextChoices):
    """Who can see an entry (specifications.md § 3.7)."""

    PRIVATE = 'private', _('private')
    # Decision 34: my accepted friends (SOC-11), no longer whoever follows me.
    FRIENDS = 'friends', _('friends')
    PUBLIC = 'public', _('public')


class Language(models.TextChoices):
    FR = 'fr', _('French')
    EN = 'en', _('English')


PSEUDO_REGEX = r'^[A-Za-z0-9_.-]{3,30}$'


class Profile(models.Model):
    """Public profile of a user (docs/data-model.md § 3.2)."""

    user = models.OneToOneField(User, on_delete=models.CASCADE, primary_key=True, related_name='profile')
    pseudo = models.TextField(_('pseudo'))
    bio = models.TextField(_('bio'), blank=True, default='', db_default='')
    avatar = models.TextField(_('avatar'), null=True, blank=True)  # path relative to MEDIA_ROOT
    default_visibility = models.TextField(
        _('default visibility'), choices=Visibility.choices,
        default=Visibility.PRIVATE, db_default=Visibility.PRIVATE,
    )
    language = models.TextField(_('language'), choices=Language.choices, default=Language.FR, db_default=Language.FR)
    # Issue #146: the kinds of works shown in my vulubu; null until I choose (the apps then ask,
    # first-launch carousel), which shows every type. Hiding a type never deletes an entry.
    work_types = ArrayField(models.TextField(choices=WorkType.choices), verbose_name=_('kinds of works'),
                            null=True, blank=True)
    # Issue #166: my order of the kinds of works, first at the top of the screens and selected by
    # default; every known type once (the disabled ones keep their place). Null: the catalogue's.
    # No duplicate: `accounts_profile_work_types_order_distinct` (RunSQL, migration 0006).
    work_types_order = ArrayField(models.TextField(choices=WorkType.choices),
                                  verbose_name=_('order of the kinds of works'), null=True, blank=True)
    last_seen_at = models.DateTimeField(_('last seen at'), null=True, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        verbose_name = _('profile')
        verbose_name_plural = _('profiles')
        constraints = [
            models.UniqueConstraint(Lower('pseudo'), name='accounts_profile_pseudo_lower_uniq'),
            models.CheckConstraint(condition=models.Q(pseudo__regex=PSEUDO_REGEX), name='accounts_profile_pseudo_format'),
            models.CheckConstraint(condition=models.Q(bio__length__lte=500), name='accounts_profile_bio_length'),
            models.CheckConstraint(
                condition=models.Q(default_visibility__in=Visibility.values),
                name='accounts_profile_default_visibility_valid',
            ),
            models.CheckConstraint(condition=models.Q(language__in=Language.values), name='accounts_profile_language_valid'),
            models.CheckConstraint(
                condition=models.Q(work_types__isnull=True)
                | (models.Q(work_types__len__gte=1) & models.Q(work_types__contained_by=WorkType.values)),
                name='accounts_profile_work_types_valid',
            ),
            models.CheckConstraint(
                condition=models.Q(work_types_order__isnull=True)
                | models.Q(work_types_order__contained_by=WorkType.values),
                name='accounts_profile_work_types_order_valid',
            ),
        ]
        indexes = [
            models.Index(fields=['last_seen_at'], name='accounts_profile_last_seen_idx'),
        ]

    def __str__(self):
        return self.pseudo



class SocialAccount(models.Model):
    """An external identity that logs in to an account (CPT-5, docs/data-model.md § 3.3)."""

    class Provider(models.TextChoices):
        GOOGLE = 'google', 'Google'

    user = models.ForeignKey(User, on_delete=models.CASCADE, related_name='social_accounts', db_index=False)
    provider = models.TextField(_('provider'), choices=Provider.choices)
    # The `sub` claim: stable, unlike the e-mail address of the Google account.
    subject = models.TextField(_('subject'))
    created_at = models.DateTimeField(auto_now_add=True, db_default=Now())

    class Meta:
        db_table = 'accounts_social_account'
        verbose_name = _('social account')
        verbose_name_plural = _('social accounts')
        constraints = [
            models.UniqueConstraint(fields=['provider', 'subject'], name='accounts_social_subject_uniq'),
            # One Google identity per account; this index also serves user_id lookups.
            models.UniqueConstraint(fields=['user', 'provider'], name='accounts_social_user_uniq'),
            models.CheckConstraint(condition=models.Q(provider__in=['google']), name='accounts_social_provider'),
            models.CheckConstraint(
                condition=models.Q(subject__length__gte=1) & models.Q(subject__length__lte=255),
                name='accounts_social_subject_length',
            ),
        ]

    def __str__(self):
        return f'{self.provider}:{self.subject}'
