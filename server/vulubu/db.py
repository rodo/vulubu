"""Database helpers shared by the apps."""
from django.db.models import CharField, TextField
from django.db.models.functions import Length

# `field__length__lte=n` in check constraints (docs/data-model.md § 1:
# `text` + `CHECK (char_length(...) <= n)`, never `varchar(n)`).
CharField.register_lookup(Length)
TextField.register_lookup(Length)


class PgEnumField(TextField):
    """A column of a PostgreSQL ENUM type (issue #24): the type, its values and their order are
    created by `RunSQL` in the migration (`CREATE TYPE … AS ENUM`), never by Django. Adding a
    value is `ALTER TYPE … ADD VALUE`; removing one means a new type and a cast of the column.
    In Python it stays a string; `choices` must list the same values as the type."""

    def __init__(self, *args, enum_name: str, **kwargs):
        self.enum_name = enum_name
        super().__init__(*args, **kwargs)

    def deconstruct(self):
        name, path, args, kwargs = super().deconstruct()
        kwargs['enum_name'] = self.enum_name
        return name, path, args, kwargs

    def db_type(self, connection):
        return self.enum_name

    def cast_db_type(self, connection):
        return self.enum_name

    def get_placeholder(self, value, compiler, connection):
        # Inserts and updates: a text parameter is cast, whatever the parameter binding.
        return f'%s::{self.enum_name}'
