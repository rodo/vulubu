"""Database helpers shared by the apps."""
from django.db.models import CharField, TextField
from django.db.models.functions import Length

# `field__length__lte=n` in check constraints (docs/data-model.md § 1:
# `text` + `CHECK (char_length(...) <= n)`, never `varchar(n)`).
CharField.register_lookup(Length)
TextField.register_lookup(Length)
