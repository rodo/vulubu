"""Issue #170: the borrower sees their loans; a loan keeps its work once the lender's account is gone."""
import django.db.models.deletion
from django.db import migrations, models


def fill_work(apps, schema_editor):
    Loan = apps.get_model('entries', 'Loan')
    Entry = apps.get_model('entries', 'Entry')
    Loan.objects.update(work_id=models.Subquery(Entry.objects.filter(pk=models.OuterRef('entry_id')).values('work_id')))


class Migration(migrations.Migration):

    dependencies = [
        ('entries', '0009_loans'),
    ]

    operations = [
        migrations.AddField(
            model_name='loan',
            name='work',
            field=models.ForeignKey(db_index=False, null=True, on_delete=django.db.models.deletion.RESTRICT,
                                    related_name='+', to='catalog.work'),
        ),
        migrations.RunPython(fill_work, migrations.RunPython.noop),
        migrations.AlterField(
            model_name='loan',
            name='work',
            field=models.ForeignKey(db_index=False, on_delete=django.db.models.deletion.RESTRICT,
                                    related_name='+', to='catalog.work'),
        ),
        migrations.AlterField(
            model_name='loan',
            name='entry',
            field=models.ForeignKey(blank=True, db_index=False, null=True,
                                    on_delete=django.db.models.deletion.CASCADE, related_name='loans',
                                    to='entries.entry'),
        ),
        migrations.AddIndex(
            model_name='loan',
            index=models.Index(fields=['work'], name='entries_loan_work_idx'),
        ),
    ]
