from procrastinate.contrib.django import app

from . import services


@app.periodic(cron='0 5 * * *')
@app.task(queue='artwork', queueing_lock='purge_share_links')
def purge_share_links(timestamp: int) -> None:
    """Issue #126: every night, delete the share links past their validity. On the `artwork`
    queue, as the other nightly tasks: the queue the worker is known to consume."""
    services.purge_share_links()
