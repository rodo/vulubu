package org.quiedeville.vulubu.core.model

/**
 * Issue #24: the form of a book, apart from its genres (a crime novel: form [NOVEL], genre
 * crime). The server's ENUM `book_kind` (docs/data-model.md § 5.2), in the same order.
 */
enum class BookKind(val apiValue: String) {
    NOVEL("novel"),
    SHORT_STORIES("short_stories"),
    NOVELLA("novella"),
    POETRY("poetry"),
    THEATRE("theatre"),
    TALE("tale"),
    COMIC("comic"),
    MANGA("manga"),
    ESSAY("essay"),
    BIOGRAPHY("biography"),
    MEMOIR("memoir"),
    NARRATIVE("narrative"),
    DIARY_LETTERS("diary_letters"),
    REFERENCE("reference"),
    PRACTICAL("practical"),
    OTHER("other");

    companion object {
        fun fromApiValue(value: String?): BookKind? = entries.firstOrNull { it.apiValue == value }
    }
}
