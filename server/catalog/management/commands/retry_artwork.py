"""Fetch once more the artwork of every work that has none (issue #174).

To run after a new provider or a new kind of artwork joins the chain (the BnF covers):
every artwork in `none` or `error`, whatever its age, is fetched again, spread over the
next hours so that the providers are not asked everything at once. A work still without
artwork then gets its later tries (ARTWORK_LATER_DELAYS) if it has any left. An artwork
found or uploaded (`ok`) is never touched.
"""
import secrets

from django.core.management.base import BaseCommand

from catalog.models import Artwork, ArtworkStatus
from catalog.services import schedule_artwork


class Command(BaseCommand):
    help = 'Fetch once more, spread over a few hours, the artwork of the works that have none.'

    def add_arguments(self, parser):
        parser.add_argument('--spread-hours', type=int, default=6,
                            help='Spread the fetches over this many hours (default: 6; 0: all now).')
        parser.add_argument('--dry-run', action='store_true', help='Count the works, fetch nothing.')

    def handle(self, *args, spread_hours=6, dry_run=False, **options):
        missing = Artwork.objects.filter(status__in=[ArtworkStatus.NONE, ArtworkStatus.ERROR])
        work_ids = list(missing.values_list('work_id', flat=True))
        if not dry_run:
            # A fresh count of attempts, as for a later try.
            missing.update(attempts=0)
            spread = max(spread_hours, 0) * 3600
            for work_id in work_ids:
                schedule_artwork(work_id, secrets.randbelow(spread) + 1 if spread else None)
        self.stdout.write(f"{len(work_ids)} artwork {'to fetch' if dry_run else 'scheduled'}.")
