"""Constraints of docs/data-model.md that Django cannot declare.

- Composite foreign keys `(work_id, work_type) → catalog_work (id, type)`:
  a details row can only point to a work of its own type (§ 5.2).
- `catalog_lookup_cache.payload` is a JSON object or array (§ 5.4).
"""
from django.db import migrations

DETAILS_TABLES = ['catalog_book_details', 'catalog_film_details', 'catalog_series_details']


def composite_fk(table):
    name = f'{table}_work_type_fk'
    return migrations.RunSQL(
        sql=(
            f'ALTER TABLE {table} ADD CONSTRAINT {name} '
            f'FOREIGN KEY (work_id, work_type) REFERENCES catalog_work (id, type) ON DELETE CASCADE'
        ),
        reverse_sql=f'ALTER TABLE {table} DROP CONSTRAINT {name}',
    )


class Migration(migrations.Migration):

    dependencies = [
        ('catalog', '0001_initial'),
    ]

    operations = [
        *[composite_fk(table) for table in DETAILS_TABLES],
        migrations.RunSQL(
            sql=(
                'ALTER TABLE catalog_lookup_cache ADD CONSTRAINT catalog_lookup_cache_payload_type '
                "CHECK (jsonb_typeof(payload) IN ('object', 'array'))"
            ),
            reverse_sql='ALTER TABLE catalog_lookup_cache DROP CONSTRAINT catalog_lookup_cache_payload_type',
        ),
    ]
