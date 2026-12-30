package org.quiedeville.vulubu.core.model

/** Values of the entry fields, with their API spelling (docs/data-model.md § 6.1). */
interface ApiValue {
    val apiValue: String
}

inline fun <reified T> fromApi(value: String?): T? where T : Enum<T>, T : ApiValue =
    enumValues<T>().firstOrNull { it.apiValue == value }

enum class EntryStatus(override val apiValue: String) : ApiValue {
    /** "To read" (book) or "to watch" (film, series): the default of a new entry. */
    PLANNED("planned"),
    IN_PROGRESS("in_progress"),
    FINISHED("finished"),
    ABANDONED("abandoned")
}

enum class Visibility(override val apiValue: String) : ApiValue {
    PRIVATE("private"),

    /** Decision 34: my accepted friends, "followers" before (local values migrated, Room v7). */
    FRIENDS("friends"),
    PUBLIC("public")
}

enum class BookFormat(override val apiValue: String) : ApiValue {
    PAPER("paper"),
    EBOOK("ebook"),
    AUDIO("audio")
}

/** Where a film or a series was seen; only films are seen at the cinema. */
enum class Medium(override val apiValue: String, val types: Set<WorkType>) : ApiValue {
    CINEMA("cinema", setOf(WorkType.FILM)),
    TV("tv", setOf(WorkType.FILM, WorkType.SERIES)),
    STREAMING("streaming", setOf(WorkType.FILM, WorkType.SERIES)),
    PHYSICAL("physical", setOf(WorkType.FILM, WorkType.SERIES))
    ;

    companion object {
        fun forType(type: WorkType): List<Medium> = entries.filter { type in it.types }
    }
}

enum class LanguageVersion(override val apiValue: String) : ApiValue {
    VO("vo"),
    VF("vf"),
    VOST("vost")
}
