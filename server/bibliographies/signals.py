"""A bibliography never outlives its last author (docs/data-model.md § 7)."""
from django.db.models import QuerySet
from django.db.models.signals import post_delete
from django.dispatch import receiver

from .models import Bibliography, BibliographyAuthor


@receiver(post_delete, sender=BibliographyAuthor)
def delete_orphan_bibliography(sender, instance, origin=None, **kwargs):
    # Deleting the bibliography itself removes its authors first: nothing more to do.
    if isinstance(origin, Bibliography) or (isinstance(origin, QuerySet) and origin.model is Bibliography):
        return
    if not BibliographyAuthor.objects.filter(bibliography_id=instance.bibliography_id).exists():
        Bibliography.objects.filter(pk=instance.bibliography_id).delete()
