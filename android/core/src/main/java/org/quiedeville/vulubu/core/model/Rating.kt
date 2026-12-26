package org.quiedeville.vulubu.core.model

/**
 * A rating of an entry: an integer from 0 to 5 (specifications.md § 3.5).
 * Every entry has two of them, an objective one and a personal one.
 */
@JvmInline
value class Rating(val value: Int) {
    init {
        require(value in MIN..MAX) { "A rating goes from $MIN to $MAX, got $value" }
    }

    companion object {
        const val MIN = 0
        const val MAX = 5
    }
}
