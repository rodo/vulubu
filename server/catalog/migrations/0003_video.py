"""Issue #17: the video type and catalog_video_details (docs/data-model.md § 5.2)."""

import django.db.models.deletion
from django.conf import settings
from django.db import migrations, models


class Migration(migrations.Migration):

    dependencies = [
        ("catalog", "0002_sql_constraints"),
        migrations.swappable_dependency(settings.AUTH_USER_MODEL),
    ]

    operations = [
        migrations.CreateModel(
            name="VideoDetails",
            fields=[
                (
                    "work",
                    models.OneToOneField(
                        on_delete=django.db.models.deletion.CASCADE,
                        primary_key=True,
                        related_name="video_details",
                        serialize=False,
                        to="catalog.work",
                    ),
                ),
                (
                    "work_type",
                    models.TextField(
                        db_default="video", default="video", editable=False
                    ),
                ),
                (
                    "platform",
                    models.TextField(
                        choices=[
                            ("youtube", "YouTube"),
                            ("vimeo", "Vimeo"),
                            ("dailymotion", "Dailymotion"),
                        ],
                        verbose_name="platform",
                    ),
                ),
                ("video_id", models.TextField(verbose_name="video id")),
                ("url", models.TextField(verbose_name="URL")),
                (
                    "channel",
                    models.TextField(blank=True, null=True, verbose_name="channel"),
                ),
                (
                    "duration_seconds",
                    models.IntegerField(
                        blank=True, null=True, verbose_name="duration (seconds)"
                    ),
                ),
                (
                    "published_on",
                    models.DateField(
                        blank=True, null=True, verbose_name="publication date"
                    ),
                ),
                (
                    "thumbnail_url",
                    models.TextField(
                        blank=True, null=True, verbose_name="thumbnail URL"
                    ),
                ),
                (
                    "unavailable_at",
                    models.DateTimeField(
                        blank=True, null=True, verbose_name="unavailable since"
                    ),
                ),
                (
                    "checked_at",
                    models.DateTimeField(blank=True, editable=False, null=True),
                ),
            ],
            options={
                "verbose_name": "video details",
                "db_table": "catalog_video_details",
            },
        ),
        migrations.RemoveConstraint(
            model_name="artwork",
            name="catalog_artwork_provider_valid",
        ),
        migrations.RemoveConstraint(
            model_name="lookupcache",
            name="catalog_lookup_cache_work_type_valid",
        ),
        migrations.RemoveConstraint(
            model_name="lookupcache",
            name="catalog_lookup_cache_provider_valid",
        ),
        migrations.RemoveConstraint(
            model_name="work",
            name="catalog_work_type_valid",
        ),
        migrations.RemoveConstraint(
            model_name="work",
            name="catalog_work_source_valid",
        ),
        migrations.AlterField(
            model_name="lookupcache",
            name="work_type",
            field=models.TextField(
                choices=[
                    ("book", "book"),
                    ("film", "film"),
                    ("series", "series"),
                    ("video", "video"),
                ]
            ),
        ),
        migrations.AlterField(
            model_name="work",
            name="source",
            field=models.TextField(
                choices=[
                    ("openlibrary", "Open Library"),
                    ("googlebooks", "Google Books"),
                    ("tmdb", "TMDB"),
                    ("omdb", "OMDb"),
                    ("tvmaze", "TVmaze"),
                    ("youtube", "YouTube"),
                    ("vimeo", "Vimeo"),
                    ("dailymotion", "Dailymotion"),
                    ("manual", "manual"),
                ],
                verbose_name="source",
            ),
        ),
        migrations.AlterField(
            model_name="work",
            name="type",
            field=models.TextField(
                choices=[
                    ("book", "book"),
                    ("film", "film"),
                    ("series", "series"),
                    ("video", "video"),
                ],
                verbose_name="type",
            ),
        ),
        migrations.AddConstraint(
            model_name="artwork",
            constraint=models.CheckConstraint(
                condition=models.Q(
                    (
                        "provider__in",
                        [
                            "openlibrary",
                            "googlebooks",
                            "tmdb",
                            "omdb",
                            "tvmaze",
                            "youtube",
                            "vimeo",
                            "dailymotion",
                            "upload",
                        ],
                    )
                ),
                name="catalog_artwork_provider_valid",
            ),
        ),
        migrations.AddConstraint(
            model_name="lookupcache",
            constraint=models.CheckConstraint(
                condition=models.Q(
                    ("work_type__in", ["book", "film", "series", "video"])
                ),
                name="catalog_lookup_cache_work_type_valid",
            ),
        ),
        migrations.AddConstraint(
            model_name="lookupcache",
            constraint=models.CheckConstraint(
                condition=models.Q(
                    (
                        "provider__in",
                        [
                            "openlibrary",
                            "googlebooks",
                            "tmdb",
                            "omdb",
                            "tvmaze",
                            "youtube",
                            "vimeo",
                            "dailymotion",
                        ],
                    )
                ),
                name="catalog_lookup_cache_provider_valid",
            ),
        ),
        migrations.AddConstraint(
            model_name="work",
            constraint=models.CheckConstraint(
                condition=models.Q(("type__in", ["book", "film", "series", "video"])),
                name="catalog_work_type_valid",
            ),
        ),
        migrations.AddConstraint(
            model_name="work",
            constraint=models.CheckConstraint(
                condition=models.Q(
                    (
                        "source__in",
                        [
                            "openlibrary",
                            "googlebooks",
                            "tmdb",
                            "omdb",
                            "tvmaze",
                            "youtube",
                            "vimeo",
                            "dailymotion",
                            "manual",
                        ],
                    )
                ),
                name="catalog_work_source_valid",
            ),
        ),
        migrations.AddIndex(
            model_name="videodetails",
            index=models.Index(
                models.OrderBy(models.F("checked_at"), nulls_first=True),
                name="catalog_video_checked_idx",
            ),
        ),
        migrations.AddConstraint(
            model_name="videodetails",
            constraint=models.CheckConstraint(
                condition=models.Q(("work_type", "video")),
                name="catalog_video_details_work_type",
            ),
        ),
        migrations.AddConstraint(
            model_name="videodetails",
            constraint=models.CheckConstraint(
                condition=models.Q(
                    ("platform__in", ["youtube", "vimeo", "dailymotion"])
                ),
                name="catalog_video_platform_valid",
            ),
        ),
        migrations.AddConstraint(
            model_name="videodetails",
            constraint=models.CheckConstraint(
                condition=models.Q(
                    models.Q(
                        ("platform", "youtube"),
                        ("video_id__regex", "^[A-Za-z0-9_-]{11}$"),
                    ),
                    models.Q(
                        ("platform", "vimeo"), ("video_id__regex", "^[0-9]{1,12}$")
                    ),
                    models.Q(
                        ("platform", "dailymotion"),
                        ("video_id__regex", "^[A-Za-z0-9]{5,20}$"),
                    ),
                    _connector="OR",
                ),
                name="catalog_video_id_format",
            ),
        ),
        migrations.AddConstraint(
            model_name="videodetails",
            constraint=models.CheckConstraint(
                condition=models.Q(
                    ("url__regex", "^https://"), ("url__length__lte", 500)
                ),
                name="catalog_video_url_format",
            ),
        ),
        migrations.AddConstraint(
            model_name="videodetails",
            constraint=models.CheckConstraint(
                condition=models.Q(("channel__length__lte", 200)),
                name="catalog_video_channel_length",
            ),
        ),
        migrations.AddConstraint(
            model_name="videodetails",
            constraint=models.CheckConstraint(
                condition=models.Q(("duration_seconds__gt", 0)),
                name="catalog_video_duration_positive",
            ),
        ),
        migrations.AddConstraint(
            model_name="videodetails",
            constraint=models.CheckConstraint(
                condition=models.Q(
                    ("thumbnail_url__regex", "^https://"),
                    ("thumbnail_url__length__lte", 500),
                ),
                name="catalog_video_thumbnail_url_format",
            ),
        ),
        migrations.AddConstraint(
            model_name="videodetails",
            constraint=models.UniqueConstraint(
                fields=("platform", "video_id"), name="catalog_video_platform_id_uniq"
            ),
        ),
        # docs/data-model.md § 5.2: a details row only points to a work of its own type.
        migrations.RunSQL(
            sql=(
                "ALTER TABLE catalog_video_details ADD CONSTRAINT catalog_video_details_work_type_fk "
                "FOREIGN KEY (work_id, work_type) REFERENCES catalog_work (id, type) ON DELETE CASCADE"
            ),
            reverse_sql="ALTER TABLE catalog_video_details DROP CONSTRAINT catalog_video_details_work_type_fk",
        ),
    ]
