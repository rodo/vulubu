from rest_framework import serializers

from .models import Visibility

# Decision 34 renamed "followers" to "friends". The Android app up to 0.7.30 still sends the
# old name: it is read as the new one, so that its waiting entries are not refused for good.
LEGACY_VISIBILITIES = {'followers': Visibility.FRIENDS}


class VisibilityField(serializers.ChoiceField):
    """An entry visibility (specifications.md § 3.7), with the old names still accepted."""

    def __init__(self, **kwargs):
        super().__init__(choices=Visibility.choices, **kwargs)

    def to_internal_value(self, data):
        if isinstance(data, str):
            data = LEGACY_VISIBILITIES.get(data, data)
        return super().to_internal_value(data)
