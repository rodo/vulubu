package org.quiedeville.vulubu.core.model

/** Type of a work in the shared catalogue (specifications.md § 3.2). */
enum class WorkType(val apiValue: String) {
    BOOK("book"),
    FILM("film"),
    SERIES("series"),

    /** Issue #17: an online video (YouTube, Vimeo, Dailymotion), added from its URL. */
    VIDEO("video"),

    /** Issue #78: a show (theatre, concert…), seen at one of its performances. */
    SHOW("show")
    ;

    companion object {
        fun fromApiValue(value: String): WorkType = entries.firstOrNull { it.apiValue == value }
            ?: throw IllegalArgumentException("Unknown work type: $value")
    }
}
