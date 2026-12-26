package org.quiedeville.vulubu.core.model

/** "Seasons watched" (FIC-7): a sorted set of season numbers; empty means the whole series. */
object Seasons {
    /** Parse "1, 2, 4-6" into [1, 2, 4, 5, 6]; null when the text is not valid. */
    fun parse(text: String, max: Int? = null): List<Int>? {
        if (text.isBlank()) return emptyList()
        val result = sortedSetOf<Int>()
        for (part in text.split(',', ';', ' ').map(String::trim).filter(String::isNotEmpty)) {
            val bounds = part.split('-').map { it.trim().toIntOrNull() ?: return null }
            val range = when (bounds.size) {
                1 -> bounds[0]..bounds[0]
                2 -> bounds[0]..bounds[1]
                else -> return null
            }
            if (range.first < 1 || range.last < range.first || range.count() > 100) return null
            if (max != null && range.last > max) return null
            result.addAll(range)
        }
        return result.toList().takeIf { it.size <= 100 }
    }

    /** Format [1, 2, 3, 5] as "1-3, 5". */
    fun format(seasons: List<Int>): String {
        if (seasons.isEmpty()) return ""
        val parts = mutableListOf<String>()
        var start = seasons.first()
        var previous = start
        for (season in seasons.drop(1) + Int.MIN_VALUE) {
            if (season != previous + 1) {
                parts += if (start == previous) "$start" else "$start-$previous"
                start = season
            }
            previous = season
        }
        return parts.joinToString(", ")
    }
}
