"""Normalisation of titles and checks of ISBNs."""
import re
import unicodedata

_NON_WORD = re.compile(r'[^a-z0-9]+')


def normalize_title(title: str) -> str:
    """Lower case, without accents or punctuation (docs/data-model.md § 5.1)."""
    decomposed = unicodedata.normalize('NFKD', title.casefold())
    ascii_only = ''.join(c for c in decomposed if not unicodedata.combining(c))
    return _NON_WORD.sub(' ', ascii_only).strip()


def clean_isbn(value: str) -> str:
    return re.sub(r'[\s-]', '', value or '').upper()


def is_valid_isbn13(isbn: str) -> bool:
    if not re.fullmatch(r'97[89]\d{10}', isbn):
        return False
    total = sum(int(d) * (1 if i % 2 == 0 else 3) for i, d in enumerate(isbn[:12]))
    return (10 - total % 10) % 10 == int(isbn[12])


def is_valid_isbn10(isbn: str) -> bool:
    if not re.fullmatch(r'\d{9}[\dX]', isbn):
        return False
    total = sum((10 - i) * (10 if c == 'X' else int(c)) for i, c in enumerate(isbn))
    return total % 11 == 0


def isbn10_to_13(isbn10: str) -> str:
    body = '978' + isbn10[:9]
    total = sum(int(d) * (1 if i % 2 == 0 else 3) for i, d in enumerate(body))
    return body + str((10 - total % 10) % 10)


def to_isbn13(value: str) -> str | None:
    """Return the ISBN-13 of a valid ISBN-10 or ISBN-13, else None (OEU-2)."""
    isbn = clean_isbn(value)
    if len(isbn) == 13 and is_valid_isbn13(isbn):
        return isbn
    if len(isbn) == 10 and is_valid_isbn10(isbn):
        return isbn10_to_13(isbn)
    return None


def isbn13_to_10(isbn13: str) -> str | None:
    if not isbn13.startswith('978'):
        return None
    body = isbn13[3:12]
    total = sum((10 - i) * int(d) for i, d in enumerate(body))
    check = (11 - total % 11) % 11
    return body + ('X' if check == 10 else str(check))
