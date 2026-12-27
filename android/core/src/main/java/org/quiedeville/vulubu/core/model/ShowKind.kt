package org.quiedeville.vulubu.core.model

/** Decision 33: the kind of a show (docs/data-model.md § 5.2); the list may grow. */
enum class ShowKind(val apiValue: String) {
    THEATRE("theatre"),
    CONCERT("concert"),
    DANCE("dance"),
    OPERA("opera"),
    MUSICAL("musical"),
    COMEDY("comedy"),
    CIRCUS("circus"),
    PUPPETRY("puppetry"),
    OTHER("other");

    companion object {
        fun fromApiValue(value: String?): ShowKind? = entries.firstOrNull { it.apiValue == value }
    }
}

/**
 * The people of a show, by role (decision 33). [field] is the details key, [suggestRole] the
 * role of `names/suggest/` (OEU-16). Playwrights and directors belong to theatre, opera and
 * musicals, opening acts to concerts; a show without kind takes them all.
 */
enum class ShowRole(val field: String, val suggestRole: String) {
    PLAYWRIGHTS("playwrights", "playwright"),
    DIRECTORS("directors", "director"),
    CAST("cast_members", "cast"),
    PERFORMERS("performers", "performer"),
    OPENING_ACTS("opening_acts", "opening_act");

    fun allowedFor(kind: ShowKind?): Boolean = when (this) {
        PLAYWRIGHTS, DIRECTORS -> kind == null || kind in STAGE_KINDS
        OPENING_ACTS -> kind == null || kind == ShowKind.CONCERT
        CAST, PERFORMERS -> true
    }

    companion object {
        val STAGE_KINDS = setOf(ShowKind.THEATRE, ShowKind.OPERA, ShowKind.MUSICAL)

        /** The `names/suggest/` role of a show's company. */
        const val COMPANY = "company"

        /** At most 20 names per role, 200 characters each (docs/data-model.md § 5.2). */
        const val MAX_NAMES = 20
        const val MAX_NAME = 200
    }
}
