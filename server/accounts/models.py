from django.contrib.auth.models import AbstractUser, BaseUserManager
from django.db import models
from django.db.models.functions import Lower
from django.utils.translation import gettext_lazy as _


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
