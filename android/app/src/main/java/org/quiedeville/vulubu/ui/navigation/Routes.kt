package org.quiedeville.vulubu.ui.navigation

/** Navigation routes of the app. */
object Routes {
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val FORGOT = "forgot"
    const val ENTRIES = "entries"
    const val ADD = "add?type={type}"
    const val MANUAL = "manual/{type}"
    const val NEW_ENTRY = "entry/new/{workId}"
    const val ENTRY = "entry/{id}"
    const val EDIT_ENTRY = "entry/{id}/edit"
    const val FEED = "feed"
    const val PROFILE = "profile"
    const val RANKINGS = "rankings"
    const val STATS = "stats"
    const val WORK = "work/{id}"
    const val USER = "user/{pseudo}"
    const val SHARED_ENTRY = "shared/{id}"
    const val PEOPLE = "people/{mode}"
    const val REPORT = "report?pseudo={pseudo}&entry={entry}"

    fun add(type: String?) = if (type == null) "add" else "add?type=$type"

    fun manual(type: String) = "manual/$type"

    fun newEntry(workId: String) = "entry/new/$workId"

    fun entry(id: String) = "entry/$id"

    fun editEntry(id: String) = "entry/$id/edit"

    fun work(id: String) = "work/$id"

    fun user(pseudo: String) = "user/${android.net.Uri.encode(pseudo)}"

    fun sharedEntry(id: String) = "shared/$id"

    fun people(mode: String) = "people/$mode"

    fun reportUser(pseudo: String) = "report?pseudo=${android.net.Uri.encode(pseudo)}"

    fun reportEntry(id: String) = "report?entry=$id"
}
