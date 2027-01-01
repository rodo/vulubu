from procrastinate.contrib.django import app

from . import services


@app.task(queue='artwork')
def fetch_artwork(work_id: str) -> None:
    """Fetch and store the artwork of a work (VIS-1), retrying later if needed."""
    outcome, delay = services.fetch_artwork(work_id)
    if outcome == services.ArtworkOutcome.RETRY:
        services.schedule_artwork(work_id, delay)


@app.task(queue='artwork')
def retry_artwork(work_id: str) -> None:
    """Issue #174: try again, days later, a work that had no artwork."""
    outcome, delay = services.retry_artwork(work_id)
    if outcome == services.ArtworkOutcome.RETRY:
        services.schedule_artwork(work_id, delay)


@app.periodic(cron='30 3 * * *')
@app.task(queue='artwork', queueing_lock='check_videos')
def check_videos(timestamp: int) -> None:
    """Issue #17: every night, check a batch of videos at their platform."""
    services.check_videos()


@app.periodic(cron='15 4 * * *')
@app.task(queue='artwork', queueing_lock='recount_names')
def recount_names(timestamp: int) -> None:
    """OEU-16: every night, recount the names of the predictive input and drop the unused ones.
    On the `artwork` queue, as `check_videos`: the queue the worker is known to consume."""
    services.recount_names()


@app.periodic(cron='45 4 * * *')
@app.task(queue='artwork', queueing_lock='purge_lookup_cache')
def purge_lookup_cache(timestamp: int) -> None:
    """Every night, drop the provider answers past their lifetime (24 hours for DATAtourisme)."""
    from .providers.http import purge_lookup_cache as purge

    purge()
