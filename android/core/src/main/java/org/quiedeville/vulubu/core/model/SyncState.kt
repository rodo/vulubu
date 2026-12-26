package org.quiedeville.vulubu.core.model

/** Local state of a row against the server (specifications.md § 6.3). */
enum class SyncState(val value: String) {
    SYNCED("synced"),
    PENDING("pending"),
    DELETING("deleting")
    ;

    companion object {
        fun from(value: String) = entries.firstOrNull { it.value == value } ?: SYNCED

        /**
         * Whether a row pulled from the server replaces the local one. A local
         * change not pushed yet is more recent than anything pulled: it wins,
         * and will reach the server at the next push (last write wins).
         */
        fun remoteWins(local: SyncState?): Boolean = local == null || local == SYNCED
    }
}
