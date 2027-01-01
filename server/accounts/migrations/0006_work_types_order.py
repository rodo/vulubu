"""Issue #166: my order of the kinds of works (docs/data-model.md § 3.2)."""
import django.contrib.postgres.fields
from django.db import migrations, models

KINDS = ['book', 'film', 'series', 'video', 'show']

# Django cannot say "no duplicate" in an array: an immutable SQL function does.
DISTINCT_SQL = """
CREATE FUNCTION accounts_text_array_distinct(items text[]) RETURNS boolean
    LANGUAGE sql IMMUTABLE PARALLEL SAFE
    AS $$ SELECT count(*) = count(DISTINCT v) FROM unnest(items) AS v $$;
ALTER TABLE accounts_profile ADD CONSTRAINT accounts_profile_work_types_order_distinct
    CHECK (work_types_order IS NULL OR accounts_text_array_distinct(work_types_order));
"""
DISTINCT_REVERSE = """
ALTER TABLE accounts_profile DROP CONSTRAINT accounts_profile_work_types_order_distinct;
DROP FUNCTION accounts_text_array_distinct(text[]);
"""


class Migration(migrations.Migration):

    dependencies = [
        ('accounts', '0005_work_types'),
    ]

    operations = [
        migrations.AddField(
            model_name='profile',
            name='work_types_order',
            field=django.contrib.postgres.fields.ArrayField(
                base_field=models.TextField(choices=[(kind, kind) for kind in KINDS]),
                blank=True, null=True, verbose_name='order of the kinds of works',
            ),
        ),
        migrations.AddConstraint(
            model_name='profile',
            constraint=models.CheckConstraint(
                condition=models.Q(('work_types_order__isnull', True), ('work_types_order__contained_by', KINDS),
                                   _connector='OR'),
                name='accounts_profile_work_types_order_valid',
            ),
        ),
        migrations.RunSQL(DISTINCT_SQL, DISTINCT_REVERSE),
    ]
