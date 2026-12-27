from procrastinate.contrib.django import app

from . import services


@app.task(queue='artwork')
def fetch_artwork(work_id: str) -> None:
    """Fetch and store the artwork of a work (VIS-1), retrying later if needed."""
    outcome, delay = services.fetch_artwork(work_id)
    if outcome == services.ArtworkOutcome.RETRY:
        services.schedule_artwork(work_id, delay)


@app.periodic(cron='30 3 * * *')
@app.task(queue='artwork', queueing_lock='check_videos')
def check_videos(timestamp: int) -> None:
    """Issue #17: every night, check a batch of videos at their platform."""
    services.check_videos()
