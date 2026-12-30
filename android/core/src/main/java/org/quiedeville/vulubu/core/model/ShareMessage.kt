package org.quiedeville.vulubu.core.model

/**
 * SOC-12 (issue #126): the message that shares a work outside vulubu, without status — book:
 * « Title » by Author (Publisher, Year); film: « Title » by Director (Year); series, video,
 * show: « Title ». A missing field is left out with its punctuation. The words come from the
 * app's resources ([quoted] puts the guillemets, [by] the "by"), so the message follows its
 * language. Same rules as the web app (web/src/social/shareMessage.ts).
 */
object ShareMessage {
    fun build(
        title: String,
        year: Int?,
        details: WorkDetails,
        quoted: (title: String) -> String,
        by: (people: String) -> String
    ): String {
        val (people, publisher) = when (details) {
            is WorkDetails.Book -> details.authors to details.publisher
            is WorkDetails.Film -> details.directors to null
            else -> return quoted(title)
        }
        val names = people.filter { it.isNotBlank() }
        val extras = listOfNotNull(publisher?.takeIf { it.isNotBlank() }, year?.toString())
        return buildString {
            append(quoted(title))
            if (names.isNotEmpty()) append(' ').append(by(names.joinToString(", ")))
            if (extras.isNotEmpty()) append(" (").append(extras.joinToString(", ")).append(')')
        }
    }

    /** The text to send: the message, then the public link on its own line when there is one. */
    fun text(message: String, url: String?): String = if (url == null) message else "$message\n$url"
}
