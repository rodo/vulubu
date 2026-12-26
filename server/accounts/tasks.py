from django.conf import settings
from django.core.mail import send_mail
from procrastinate import RetryStrategy
from procrastinate.contrib.django import app


@app.task(queue='default', retry=RetryStrategy(max_attempts=5, wait=60))
def send_email(to: str, subject: str, body: str) -> None:
    """Send a plain-text e-mail outside of the request (specifications.md § 8)."""
    send_mail(subject, body, settings.DEFAULT_FROM_EMAIL, [to])
