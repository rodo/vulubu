package org.quiedeville.vulubu.ui.navigation

/** Navigation routes of the app. */
object Routes {
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val FORGOT = "forgot"
    const val ENTRIES = "entries"
    const val ADD = "add?type={type}&url={url}"
    const val MANUAL = "manual/{type}"
    const val NEW_ENTRY = "entry/new/{workId}?recommendation={recommendation}"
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
    const val REPORT =
        "report?pseudo={pseudo}&entry={entry}&recommendation={recommendation}&work={work}"
    const val BOOK_DETAILS = "work/{id}/book-details"
    const val SHOW_DETAILS = "work/{id}/show-details"
    const val ADD_PERFORMANCE = "work/{id}/add-performance"
    const val INBOX = "recommendations"
    const val FRIEND_REQUESTS = "friend-requests"
    const val RECOMMEND = "work/{id}/recommend?title={title}"
    const val LENT_BOOKS = "lent-books"
    const val BORROWED_BOOKS = "borrowed-books"

    fun add(type: String?) = if (type == null) "add" else "add?type=$type"

    /** Issue #17: a video shared from another app (its URL, or a text that contains it). */
    fun shareVideo(text: String) = "add?type=video&url=${android.net.Uri.encode(text)}"

    fun manual(type: String) = "manual/$type"

    fun newEntry(workId: String) = "entry/new/$workId"

    /** SOC-10: Accept in the inbox; saving the entry accepts the recommendation. */
    fun acceptRecommendation(workId: String, id: Long) = "entry/new/$workId?recommendation=$id"

    fun entry(id: String) = "entry/$id"

    fun editEntry(id: String) = "entry/$id/edit"

    fun work(id: String) = "work/$id"

    fun recommend(id: String, title: String) =
        "work/$id/recommend?title=${android.net.Uri.encode(title)}"

    fun user(pseudo: String) = "user/${android.net.Uri.encode(pseudo)}"

    fun sharedEntry(id: String) = "shared/$id"

    fun people(mode: String) = "people/$mode"

    fun reportUser(pseudo: String) = "report?pseudo=${android.net.Uri.encode(pseudo)}"

    fun reportEntry(id: String) = "report?entry=$id"

    fun reportRecommendation(id: Long) = "report?recommendation=$id"

    /** Issue #39: a wrong publisher or collection. */
    fun reportWork(id: String) = "report?work=$id"

    fun bookDetails(id: String) = "work/$id/book-details"
    fun showDetails(id: String) = "work/$id/show-details"
    fun addPerformance(id: String) = "work/$id/add-performance"
}
