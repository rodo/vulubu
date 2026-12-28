# Issue #24: the form of a book, a PostgreSQL ENUM (docs/data-model.md § 5.2).

from django.db import migrations

import vulubu.db

BOOK_KINDS = (
    'novel', 'short_stories', 'novella', 'poetry', 'theatre', 'tale', 'comic', 'manga',
    'essay', 'biography', 'memoir', 'narrative', 'diary_letters', 'reference', 'practical', 'other',
)


class Migration(migrations.Migration):

    dependencies = [
        ("catalog", "0006_show_url"),
    ]

    operations = [
        migrations.RunSQL(
            "CREATE TYPE book_kind AS ENUM (%s)" % ", ".join(f"'{kind}'" for kind in BOOK_KINDS),
            "DROP TYPE book_kind",
        ),
        migrations.AddField(
            model_name="bookdetails",
            name="kind",
            field=vulubu.db.PgEnumField(
                blank=True,
                choices=[
                    ("novel", "novel"), ("short_stories", "short stories"), ("novella", "novella"),
                    ("poetry", "poetry"), ("theatre", "play"), ("tale", "tale"), ("comic", "comic"),
                    ("manga", "manga"), ("essay", "essay"), ("biography", "biography"),
                    ("memoir", "memoir"), ("narrative", "narrative non-fiction"),
                    ("diary_letters", "diary or letters"), ("reference", "non-fiction"),
                    ("practical", "how-to"), ("other", "other"),
                ],
                enum_name="book_kind",
                null=True,
                verbose_name="form",
            ),
        ),
    ]
