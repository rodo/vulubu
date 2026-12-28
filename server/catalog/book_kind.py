"""Issue #24: the form of a book guessed from Open Library subjects and Google Books
categories, prudently: one clear form or nothing. The user can change it."""
import re

from .models import BookKind

# Whole words, case ignored. Only labels that name a form, never a theme ("History",
# "Science", "Travel" are subjects of novels too).
_SIGNS = {
    BookKind.MANGA: ('manga',),
    BookKind.COMIC: ('comics & graphic novels', 'comic books, strips, etc.', 'comic books', 'graphic novels',
                     'bandes dessinées', 'bande dessinée'),
    BookKind.POETRY: ('poetry', 'poems', 'poésie', 'poèmes'),
    BookKind.THEATRE: ('drama', 'plays', 'théâtre'),
    BookKind.SHORT_STORIES: ('short stories', 'nouvelles'),
    BookKind.TALE: ('fairy tales', 'folk tales', 'fables', 'contes'),
    BookKind.ESSAY: ('essays', 'essais'),
    BookKind.BIOGRAPHY: ('biography', 'biographie'),
    BookKind.MEMOIR: ('autobiography', 'memoirs', 'mémoires', 'autobiographie'),
    BookKind.DIARY_LETTERS: ('diaries', 'correspondence', 'correspondance'),
    BookKind.PRACTICAL: ('cooking', 'cookery', 'cuisine', 'self-help', 'guidebooks', 'do-it-yourself'),
}
_PATTERNS = {kind: re.compile(r'(?<!\w)(?:%s)(?!\w)' % '|'.join(map(re.escape, signs)), re.IGNORECASE)
             for kind, signs in _SIGNS.items()}
# "Fiction" alone: most often a novel.
_FICTION = re.compile(r'^(?:fiction|fiction, general|roman|romans|novel)$', re.IGNORECASE)


def guess_book_kind(labels) -> str | None:
    labels = [label.strip() for label in labels or [] if label and label.strip()]
    found = {kind for label in labels for kind, pattern in _PATTERNS.items() if pattern.search(label)}
    # A manga is a comic too.
    if BookKind.MANGA in found:
        found.discard(BookKind.COMIC)
    if len(found) == 1:
        return found.pop().value
    if not found and any(_FICTION.match(label) for label in labels):
        return BookKind.NOVEL.value
    return None
