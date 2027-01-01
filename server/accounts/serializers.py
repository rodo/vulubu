from django.contrib.auth import password_validation
from django.utils.translation import gettext_lazy as _
from rest_framework import serializers
from rest_framework_simplejwt.serializers import TokenObtainPairSerializer

from catalog.models import WorkType
from vulubu.images import media_url

from .fields import VisibilityField
from .models import PSEUDO_REGEX, Language, Profile, User
from .services import normalize_email


def validate_pseudo_unique(value, exclude_user=None):
    queryset = Profile.objects.filter(pseudo__iexact=value)
    if exclude_user is not None:
        queryset = queryset.exclude(user=exclude_user)
    if queryset.exists():
        raise serializers.ValidationError(_('This pseudo is already taken.'), code='pseudo_taken')
    return value


class RegisterSerializer(serializers.Serializer):
    email = serializers.EmailField(max_length=254)
    password = serializers.CharField(write_only=True, trim_whitespace=False)
    pseudo = serializers.RegexField(PSEUDO_REGEX, error_messages={
        'invalid': _('3 to 30 letters, digits, dots, dashes or underscores.'),
    })
    language = serializers.ChoiceField(choices=Language.choices, default=Language.FR)

    def validate_email(self, value):
        value = normalize_email(value)
        if User.objects.filter(email__iexact=value).exists():
            raise serializers.ValidationError(_('An account already uses this e-mail address.'), code='email_taken')
        return value

    def validate_pseudo(self, value):
        return validate_pseudo_unique(value)

    def validate(self, attrs):
        password_validation.validate_password(attrs['password'], User(email=attrs['email']))
        return attrs


class EmailTokenObtainPairSerializer(TokenObtainPairSerializer):
    """Log in with the e-mail address, in any case; the address must be verified."""

    default_error_messages = {
        **TokenObtainPairSerializer.default_error_messages,
        'email_not_verified': _('Confirm your e-mail address first: we sent you a link.'),
    }

    def validate(self, attrs):
        attrs[self.username_field] = normalize_email(attrs.get(self.username_field, ''))
        data = super().validate(attrs)
        if self.user.email_verified_at is None:
            from rest_framework.exceptions import PermissionDenied
            raise PermissionDenied(self.error_messages['email_not_verified'], code='email_not_verified')
        return data


class EmailSerializer(serializers.Serializer):
    email = serializers.EmailField(max_length=254)

    def validate_email(self, value):
        return normalize_email(value)


class TokenPairSerializer(serializers.Serializer):
    """Answer of a password login: the token pair (documentation of the schema only)."""

    access = serializers.CharField()
    refresh = serializers.CharField()


class LogoutSerializer(serializers.Serializer):
    refresh = serializers.CharField()


class MeSerializer(serializers.ModelSerializer):
    email = serializers.EmailField(source='user.email', read_only=True)
    email_verified = serializers.SerializerMethodField()
    date_joined = serializers.DateTimeField(source='user.date_joined', read_only=True)
    is_staff = serializers.BooleanField(source='user.is_staff', read_only=True)
    has_password = serializers.SerializerMethodField()
    avatar_url = serializers.SerializerMethodField()
    default_visibility = VisibilityField(required=False)
    # Issue #146: null until chosen (every type shown, the apps ask); at least one type once chosen.
    work_types = serializers.ListField(child=serializers.ChoiceField(choices=WorkType.choices), allow_null=True,
                                       allow_empty=False, required=False)
    # Issue #166: my order of the kinds of works; null for the catalogue's. Saved whole: each
    # known type once, those left out added at the end in the catalogue's order.
    work_types_order = serializers.ListField(child=serializers.ChoiceField(choices=WorkType.choices),
                                             allow_null=True, required=False)

    class Meta:
        model = Profile
        fields = [
            'email', 'email_verified', 'pseudo', 'bio', 'avatar_url', 'default_visibility', 'language',
            'work_types', 'work_types_order', 'date_joined', 'is_staff', 'has_password',
        ]
        validators = []

    def get_has_password(self, profile) -> bool:
        """False for an account created with Google: deletion then asks the pseudo."""
        return profile.user.has_usable_password()

    def get_email_verified(self, profile) -> bool:
        return profile.user.email_verified_at is not None

    def get_avatar_url(self, profile) -> str | None:
        return media_url(profile.avatar)

    def validate_work_types(self, value):
        """In the catalog's order, each once; null is not a choice once one was saved."""
        if value is None:
            raise serializers.ValidationError(_('Choose at least one kind of work.'), code='required')
        return [t for t in WorkType.values if t in value]

    def validate_work_types_order(self, value):
        if value is None:
            return None
        order = list(dict.fromkeys(value))
        return order + [t for t in WorkType.values if t not in order]

    def validate_pseudo(self, value):
        import re
        if not re.match(PSEUDO_REGEX, value):
            raise serializers.ValidationError(_('3 to 30 letters, digits, dots, dashes or underscores.'), code='invalid')
        return validate_pseudo_unique(value, exclude_user=self.instance.user)

    def validate_bio(self, value):
        if len(value) > 500:
            raise serializers.ValidationError(_('500 characters at most.'), code='max_length')
        return value


class DeleteAccountSerializer(serializers.Serializer):
    """The password, or the pseudo for an account without password (Google sign-in)."""

    password = serializers.CharField(trim_whitespace=False, required=False)
    pseudo = serializers.CharField(required=False)


class GoogleSignInSerializer(serializers.Serializer):
    id_token = serializers.CharField(max_length=4096, trim_whitespace=False)
    # Only for a new account, after a `pseudo_required` answer.
    pseudo = serializers.RegexField(PSEUDO_REGEX, required=False, error_messages={
        'invalid': _('3 to 30 letters, digits, dots, dashes or underscores.'),
    })
    language = serializers.ChoiceField(choices=Language.choices, default=Language.FR)

    def validate_pseudo(self, value):
        return validate_pseudo_unique(value)


class GoogleTokenSerializer(serializers.Serializer):
    access = serializers.CharField()
    refresh = serializers.CharField()
    created = serializers.BooleanField(help_text='a new account was created')


class AvatarSerializer(serializers.Serializer):
    file = serializers.FileField()
