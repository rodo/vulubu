from procrastinate.contrib.django import app

from . import services


@app.task(queue='artwork')
def fetch_artwork(work_id: str) -> None:
    """Fetch and store the artwork of a work (VIS-1), retrying later if needed."""
    outcome, delay = services.fetch_artwork(work_id)
    if outcome == services.ArtworkOutcome.RETRY:
        services.schedule_artwork(work_id, delay)
