"""Constraints of docs/data-model.md § 6.1 that Django cannot declare.

- Composite foreign key `(work_id, work_type) → catalog_work (id, type)`:
  the type copied in the entry is always the work's type.
- Season numbers are positive.
"""
from django.db import migrations


class Migration(migrations.Migration):

    dependencies = [
        ('catalog', '0002_sql_constraints'),
        ('entries', '0001_initial'),
    ]

    operations = [
        migrations.RunSQL(
            sql=(
                'ALTER TABLE entries_entry ADD CONSTRAINT entries_entry_work_type_fk '
                'FOREIGN KEY (work_id, work_type) REFERENCES catalog_work (id, type) ON DELETE RESTRICT'
            ),
            reverse_sql='ALTER TABLE entries_entry DROP CONSTRAINT entries_entry_work_type_fk',
        ),
        migrations.RunSQL(
            sql=(
                'ALTER TABLE entries_entry ADD CONSTRAINT entries_seasons_positive '
                'CHECK (seasons_watched IS NULL OR 0 < ALL (seasons_watched))'
            ),
            reverse_sql='ALTER TABLE entries_entry DROP CONSTRAINT entries_seasons_positive',
        ),
    ]
