from django.apps import AppConfig
from django.utils.translation import gettext_lazy as _


class BibliographiesConfig(AppConfig):
    default_auto_field = 'django.db.models.BigAutoField'
    name = 'bibliographies'
    verbose_name = _('Bibliographies')

    def ready(self):
        from . import signals  # noqa: F401  (registers the receivers)
