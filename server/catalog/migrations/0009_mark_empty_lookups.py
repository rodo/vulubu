# Issue #88: the answers without results cached before 0008 were left `empty = false`, so they
# kept their 30 days. Mark them once, so that they are asked again the next day and purged.

from django.db import migrations

# A frozen copy of catalog.providers.http.is_empty at the time of this migration.
NOT_FOUND = {'__status__': 404}
RESULT_KEYS = ('docs', 'items', 'results', 'Search', 'records')


def is_empty(payload) -> bool:
    if payload == NOT_FOUND or payload == []:
        return True
    if not isinstance(payload, dict):
        return False
    if payload.get('Response') == 'False' or payload.get('totalItems') == 0:
        return True
    return any(key in payload and not payload[key] for key in RESULT_KEYS)


def mark_empty(apps, schema_editor):
    LookupCache = apps.get_model('catalog', 'LookupCache')
    ids = [entry.pk for entry in LookupCache.objects.filter(empty=False).only('pk', 'payload').iterator()
           if is_empty(entry.payload)]
    for start in range(0, len(ids), 1000):
        LookupCache.objects.filter(pk__in=ids[start:start + 1000]).update(empty=True)


class Migration(migrations.Migration):

    dependencies = [
        ("catalog", "0008_bnf_provider"),
    ]

    operations = [
        # Going back leaves the marks: 0008 drops the column anyway.
        migrations.RunPython(mark_empty, migrations.RunPython.noop),
    ]
