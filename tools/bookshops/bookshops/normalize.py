"""Name normalisation, used to spot the duplicates of the Ministry file (and later to match OSM)."""

import re
import unicodedata

# Words dropped at the start of a name: "LIBRAIRIE ZANNINI" and "ZANNINI" are the same shop.
LEADING_WORDS = {'librairie', 'librairies', 'la', 'le', 'les', 'l', 'de', 'du', 'des', 'd'}


def strip_accents(text):
    decomposed = unicodedata.normalize('NFKD', text)
    return ''.join(c for c in decomposed if not unicodedata.combining(c))


def normalize_name(name):
    """Lower case, no accents, no punctuation, single spaces, leading "librairie" and articles removed.

    A name made only of dropped words ("LIBRAIRIE", "LA LIBRAIRIE") keeps them, so it is never empty.
    """
    words = re.sub(r'[^a-z0-9]+', ' ', strip_accents(name).lower()).split()
    start = 0
    while start < len(words) and words[start] in LEADING_WORDS:
        start += 1
    kept = words[start:] or words
    return ' '.join(kept)
