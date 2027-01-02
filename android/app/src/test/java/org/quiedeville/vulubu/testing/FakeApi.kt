package org.quiedeville.vulubu.testing

import java.io.IOException
import java.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.quiedeville.vulubu.core.api.AdminStats
import org.quiedeville.vulubu.core.api.AppVersion
import org.quiedeville.vulubu.core.api.AuthorDto
import org.quiedeville.vulubu.core.api.BookDetailsFill
import org.quiedeville.vulubu.core.api.BorrowedLoanDto
import org.quiedeville.vulubu.core.api.CandidateDto
import org.quiedeville.vulubu.core.api.DeleteAccountRequest
import org.quiedeville.vulubu.core.api.EmailRequest
import org.quiedeville.vulubu.core.api.EntryCounts
import org.quiedeville.vulubu.core.api.EntryDto
import org.quiedeville.vulubu.core.api.EntryWrite
import org.quiedeville.vulubu.core.api.ExternalWorkRequest
import org.quiedeville.vulubu.core.api.FRIEND_NONE
import org.quiedeville.vulubu.core.api.FRIEND_RECEIVED
import org.quiedeville.vulubu.core.api.FRIEND_SENT
import org.quiedeville.vulubu.core.api.FriendDto
import org.quiedeville.vulubu.core.api.FriendRequestCount
import org.quiedeville.vulubu.core.api.FriendRequestDto
import org.quiedeville.vulubu.core.api.FriendState
import org.quiedeville.vulubu.core.api.GoogleSignInRequest
import org.quiedeville.vulubu.core.api.GoogleTokens
import org.quiedeville.vulubu.core.api.LoanDto
import org.quiedeville.vulubu.core.api.LoanWrite
import org.quiedeville.vulubu.core.api.LoginRequest
import org.quiedeville.vulubu.core.api.LookupResult
import org.quiedeville.vulubu.core.api.ManualWorkRequest
import org.quiedeville.vulubu.core.api.Me
import org.quiedeville.vulubu.core.api.MePatch
import org.quiedeville.vulubu.core.api.MissingArtwork
import org.quiedeville.vulubu.core.api.MyViewingDto
import org.quiedeville.vulubu.core.api.NameSuggestionDto
import org.quiedeville.vulubu.core.api.PerformanceDto
import org.quiedeville.vulubu.core.api.PerformanceWrite
import org.quiedeville.vulubu.core.api.PublicProfile
import org.quiedeville.vulubu.core.api.RankingRow
import org.quiedeville.vulubu.core.api.RecommendRequest
import org.quiedeville.vulubu.core.api.RecommendResult
import org.quiedeville.vulubu.core.api.RecommendationCount
import org.quiedeville.vulubu.core.api.RecommendationDto
import org.quiedeville.vulubu.core.api.RefreshRequest
import org.quiedeville.vulubu.core.api.RegisterRequest
import org.quiedeville.vulubu.core.api.ReportRequest
import org.quiedeville.vulubu.core.api.ShareLinkDto
import org.quiedeville.vulubu.core.api.SharedEntryDto
import org.quiedeville.vulubu.core.api.SharedEntryPage
import org.quiedeville.vulubu.core.api.ShowDetailsFill
import org.quiedeville.vulubu.core.api.SyncPage
import org.quiedeville.vulubu.core.api.TokenPair
import org.quiedeville.vulubu.core.api.UserSummary
import org.quiedeville.vulubu.core.api.VenueDto
import org.quiedeville.vulubu.core.api.VenueWrite
import org.quiedeville.vulubu.core.api.ViewingDto
import org.quiedeville.vulubu.core.api.ViewingWrite
import org.quiedeville.vulubu.core.api.VulubuApi
import org.quiedeville.vulubu.core.api.WorkDto
import retrofit2.HttpException
import retrofit2.Response

/** An in-memory vulubu server, enough for the app's flows and the sync. */
class FakeApi : VulubuApi {
    val works = mutableMapOf<String, WorkDto>()
    val entries = linkedMapOf<String, EntryDto>()
    var lookupResult = LookupResult()
    var refusedEntries = mutableSetOf<String>()
    var pageSize = 100
    var clock = Instant.parse("2026-12-01T10:00:00Z")
    val calls = mutableListOf<String>()

    /** Server answer to a manual work: an existing work id, to test the id swap. */
    var manualWorkAnswer: String? = null

    /** Issue #78: the venues the server knows. */
    val venues = mutableMapOf<String, VenueDto>()

    /** Server answer to a new venue: a venue it already knew, to test the id swap. */
    var venueAnswer: String? = null

    /** Performances whose id another show already uses: refused for good. */
    val refusedPerformances = mutableSetOf<String>()

    /** Server answer to a new performance: the show's same performance, under its own id. */
    var performanceAnswer: String? = null

    fun addVenue(id: String, name: String = "Le Quartz", city: String = "Brest") =
        VenueDto(id, name, city = city).also { venues[id] = it }

    /** A show on the server, with one performance per given id (venues added by [addVenue]). */
    fun addShow(
        id: String,
        title: String = "Feu !",
        venueId: String,
        vararg performanceIds: String
    ) = WorkDto(
        id = id,
        type = "show",
        title = title,
        performances = performanceIds.map {
            PerformanceDto(it, venues.getValue(venueId), startsOn = "2027-01-15")
        }
    ).also { works[id] = it }

    private fun performance(body: PerformanceWrite): PerformanceDto {
        val venue = venues[body.venueId]
            ?: httpError(400, """{"detail":"Unknown venue.","code":"unknown_venue"}""")
        return PerformanceDto(
            body.id,
            venue,
            body.hall,
            body.startsOn,
            body.startsAt,
            body.endsAt,
            body.timezone
        )
    }

    private fun tick(): String {
        clock = clock.plusSeconds(1)
        return clock.toString()
    }

    private fun httpError(code: Int, body: String): Nothing =
        throw HttpException(Response.error<Any>(code, body.toResponseBody()))

    fun addWork(
        id: String,
        type: String = "book",
        title: String = "Dune",
        people: List<String> = listOf("Frank Herbert")
    ) = WorkDto(id = id, type = type, title = title, people = people).also { works[id] = it }

    /** An entry written on another device. */
    fun remoteEntry(
        id: String,
        workId: String,
        rating: Int = 3,
        deleted: Boolean = false,
        performanceId: String? = null
    ): EntryDto {
        val work = works.getValue(workId)
        return EntryDto(
            id = id, work = work, workType = work.type, finishedOn = "2026-11-30",
            ratingObjective = rating,
            ratingPersonal = rating, updatedAt = tick(), deleted = deleted, tags = listOf("polar"),
            performanceId = performanceId
        ).also { entries[id] = it }
    }

    override suspend fun register(body: RegisterRequest): Me {
        calls += "register"
        if (body.pseudo ==
            "taken"
        ) {
            httpError(
                400,
                """{"detail":"Invalid input.","code":"invalid","errors":{"pseudo":["Already taken."]}}"""
            )
        }
        return Me(body.email, false, body.pseudo)
    }

    /** CPT-5: Google identities (ID token → pseudo) that already have an account. */
    val googleAccounts = mutableMapOf<String, String>()
    val googleCalls = mutableListOf<GoogleSignInRequest>()

    override suspend fun googleSignIn(body: GoogleSignInRequest): GoogleTokens {
        googleCalls += body
        val known = googleAccounts[body.idToken]
        if (known == null && body.pseudo == null) {
            httpError(
                400,
                """{"detail":"Choose a pseudo to create your account.","code":"pseudo_required"}"""
            )
        }
        if (body.pseudo == "taken") {
            httpError(
                400,
                """{"detail":"Invalid input.","code":"invalid","errors":{"pseudo":["This pseudo is already taken."]}}"""
            )
        }
        val pseudo = known ?: body.pseudo!!.also { googleAccounts[body.idToken] = it }
        me = me.copy(email = "$pseudo@gmail.com", pseudo = pseudo, hasPassword = false)
        return GoogleTokens("access", "refresh", created = known == null)
    }

    override suspend fun login(body: LoginRequest): TokenPair {
        calls += "login"
        return when (body.password) {
            "good" -> TokenPair("access", "refresh")
            "unverified" -> httpError(
                403,
                """{"detail":"Verify your e-mail address first.","code":"email_not_verified"}"""
            )
            else -> httpError(
                401,
                """{"detail":"Wrong e-mail address or password.","code":"no_active_account"}"""
            )
        }
    }

    override suspend fun logout(body: RefreshRequest): Response<Unit> {
        calls += "logout"
        return Response.success(Unit)
    }

    override suspend fun resetPassword(body: EmailRequest): Response<Unit> {
        calls += "reset"
        return Response.success(Unit)
    }

    override suspend fun resendVerification(body: EmailRequest): Response<Unit> {
        calls += "resend"
        return Response.success(Unit)
    }

    override suspend fun me(): Me {
        if (meDown) throw IOException("offline")
        return me
    }

    override suspend fun lookup(
        type: String,
        query: String?,
        author: String?,
        isbn: String?,
        url: String?,
        city: String?
    ): LookupResult {
        calls += "lookup:$type:${query ?: ""}:${isbn ?: ""}" + (url?.let { ":$it" } ?: "") +
            (city?.let { ":$it" } ?: "")
        return lookupResult
    }

    override suspend fun createExternalWork(body: ExternalWorkRequest): WorkDto {
        calls += "createExternal:${body.externalId}"
        return addWork(
            "01940000-0000-7000-8000-0000000000e1",
            body.type,
            "Created " + body.externalId
        )
    }

    /** The last manual work received, as sent. */
    var lastManual: ManualWorkRequest? = null

    override suspend fun createManualWork(body: ManualWorkRequest): WorkDto {
        calls += "createManual:${body.id}"
        lastManual = body
        manualWorkAnswer?.let { return works.getValue(it) }
        if (body.type == "show" && body.performances.isNullOrEmpty()) {
            httpError(
                400,
                """{"detail":"A show needs at least one performance.","code":"invalid"}"""
            )
        }
        return WorkDto(
            id = body.id,
            type = body.type,
            title = body.title,
            details = body.details,
            performances = body.performances.orEmpty().map(::performance)
        ).also {
            works[it.id] =
                it
        }
    }

    override suspend fun work(id: String) =
        works[id] ?: httpError(404, """{"detail":"Not found.","code":"not_found"}""")

    val bookFills = mutableListOf<Pair<String, BookDetailsFill>>()

    /** Issue #39: the server fills only an empty field. */
    override suspend fun fillBookDetails(id: String, body: BookDetailsFill): WorkDto {
        calls += "fill:$id"
        bookFills += id to body
        val work = works[id] ?: httpError(404, """{"detail":"Not found.","code":"not_found"}""")
        val details = work.details.toMutableMap()
        body.details.publisher?.let { details.putIfAbsent("publisher", JsonPrimitive(it)) }
        body.details.collection?.let { details.putIfAbsent("collection", JsonPrimitive(it)) }
        body.details.kind?.let { details.putIfAbsent("kind", JsonPrimitive(it)) }
        return work.copy(details = JsonObject(details)).also { works[id] = it }
    }

    val showFills = mutableListOf<Pair<String, ShowDetailsFill>>()

    /** OEU-18: the server fills only the empty fields of a show. */
    override suspend fun fillShowDetails(id: String, body: ShowDetailsFill): WorkDto {
        calls += "fillShow:$id"
        showFills += id to body
        val work = works[id] ?: httpError(404, """{"detail":"Not found.","code":"not_found"}""")
        val details = work.details.toMutableMap()
        body.details.forEach { (k, v) -> details.putIfAbsent(k, v) }
        return work.copy(details = JsonObject(details)).also { works[id] = it }
    }

    /** OEU-16: names by role; set [namesDown] to answer like a server out of reach. */
    val names = mutableMapOf<String, List<String>>()
    var namesDown = false

    override suspend fun suggestNames(role: String, query: String): List<NameSuggestionDto> {
        calls += "names:$role:$query"
        if (namesDown) throw java.io.IOException("offline")
        return names[role].orEmpty().filter {
            it.contains(query, ignoreCase = true)
        }.map { NameSuggestionDto(it, 1) }
    }

    /** OEU-17: the known venue at a town code, whatever the coordinates. */
    val nearby = mutableMapOf<String, String>()

    override suspend fun nearbyVenue(
        insee: String,
        latitude: Double,
        longitude: Double
    ): Response<VenueDto> {
        calls += "nearby:$insee"
        val venue = nearby[insee]?.let(venues::get) ?: return Response.success<VenueDto>(204, null)
        return Response.success(venue)
    }

    override suspend fun searchVenues(query: String, city: String?): List<VenueDto> {
        calls += "venues:$query"
        return venues.values.filter { it.name.contains(query, ignoreCase = true) }
    }

    override suspend fun createVenue(body: VenueWrite): VenueDto {
        calls += "createVenue:${body.id}"
        venueAnswer?.let { return venues.getValue(it) }
        return venues.getOrPut(body.id) { VenueDto(body.id, body.name, city = body.city) }
    }

    override suspend fun addPerformance(workId: String, body: PerformanceWrite): PerformanceDto {
        calls += "addPerformance:${body.id}"
        if (body.id in refusedPerformances) {
            httpError(
                400,
                """{"detail":"This id is already used by another show.","code":"conflict"}"""
            )
        }
        val work = works[workId] ?: httpError(404, """{"detail":"Not found.","code":"not_found"}""")
        performanceAnswer?.let { same ->
            return work.performances.first { it.id == same }.copy(code = "already_exists")
        }
        work.performances.firstOrNull { it.id == body.id }?.let { return it }
        return performance(body).also {
            works[workId] = work.copy(performances = work.performances + it)
        }
    }

    override suspend fun syncEntries(since: String?, after: String?): SyncPage {
        calls += "sync:${since ?: ""}:${after ?: ""}"
        val sorted = entries.values.sortedBy { it.updatedAt }
        val start = when {
            after != null -> sorted.indexOfFirst { it.updatedAt > after }.let {
                if (it <
                    0
                ) {
                    sorted.size
                } else {
                    it
                }
            }
            since != null -> sorted.indexOfFirst { it.updatedAt >= since }.let {
                if (it <
                    0
                ) {
                    sorted.size
                } else {
                    it
                }
            }
            else -> 0
        }
        val page = sorted.drop(start).take(pageSize)
        val more = start + page.size < sorted.size
        val cursor = page.lastOrNull()?.updatedAt ?: since ?: clock.toString()
        return SyncPage(page, cursor, if (more) cursor else null)
    }

    /** The last body of each `PUT entries/{id}/`. */
    val putBodies = mutableMapOf<String, EntryWrite>()

    override suspend fun putEntry(id: String, body: EntryWrite): EntryDto {
        calls += "put:$id"
        putBodies[id] = body
        if (id in
            refusedEntries
        ) {
            // The server's validation body: the field message is in `errors`.
            httpError(
                400,
                """{"detail":"Invalid input.","code":"invalid",""" +
                    """"errors":{"rating_objective":["The rating must be 0 to 5."]}}"""
            )
        }
        val work =
            works[body.workId] ?: httpError(400, """{"detail":"Unknown work.","code":"invalid"}""")
        if (body.performanceId != null && work.performances.none { it.id == body.performanceId }) {
            httpError(400, """{"detail":"Not a performance of this show.","code":"invalid"}""")
        }
        return EntryDto(
            id = id, work = work, workType = work.type, finishedOn = body.finishedOn,
            status = body.status,
            ratingObjective = body.ratingObjective, ratingPersonal = body.ratingPersonal,
            review = body.review, sharedNote = body.sharedNote, quote = body.quote,
            visibility = body.visibility,
            bookFormat = body.bookFormat, medium = body.medium,
            languageVersion = body.languageVersion, seasonsWatched = body.seasonsWatched,
            performanceId = body.performanceId,
            tags = body.tags.sortedBy { it.lowercase() }, updatedAt = tick(),
            // FIC-8: left out, the loans stay; sent, they are created or returned by id.
            loans = mergeLoans(entries[id]?.loans.orEmpty(), body.loans)
        ).also { entries[id] = it }
    }

    private fun mergeLoans(known: List<LoanDto>, sent: List<LoanWrite>?): List<LoanDto> {
        if (sent == null) return known
        val byId = known.associateBy { it.id }.toMutableMap()
        for (loan in sent) {
            val old = byId[loan.id]
            byId[loan.id] = old?.copy(returnedOn = old.returnedOn ?: loan.returnedOn)
                ?: LoanDto(
                    loan.id,
                    loan.borrower?.let {
                        AuthorDto(it)
                    },
                    loan.lentOn,
                    loan.returnedOn
                )
        }
        return byId.values.sortedByDescending { it.lentOn }
    }

    override suspend fun deleteEntry(id: String): Response<Unit> {
        calls += "delete:$id"
        val entry = entries[id] ?: return Response.error(404, "{}".toResponseBody())
        entries[id] = entry.copy(deleted = true, updatedAt = tick())
        return Response.success(204, Unit)
    }

    override suspend fun appVersion() = AppVersion(1, "0.1.0")

    // ── Social (SOC-1 to SOC-4) and account ──────────────────────────

    // Issue #146: an account that already chose every kind of work (no carousel); a test of the
    // carousel sets `workTypes = null`.
    var me = Me(
        "reader@example.org",
        true,
        "reader",
        defaultVisibility = "friends",
        workTypes = listOf("book", "film", "series", "video", "show")
    )
    val people = linkedMapOf<String, String>() // pseudo -> bio
    val following = mutableSetOf<String>()
    val followers = mutableSetOf<String>()
    val shared = mutableListOf<SharedEntryDto>()
    var deletePassword = "good"
    var exportBody = "{}"

    fun addPerson(pseudo: String, bio: String = "") = also { people[pseudo] = bio }

    /** Someone else's entry; `followers` entries need a subscription. */
    fun sharedEntry(
        id: String,
        author: String,
        workId: String,
        visibility: String = "public",
        note: String = ""
    ) = works.getValue(workId).let { work ->
        SharedEntryDto(
            id = id,
            author = AuthorDto(
                author
            ),
            work = work, workType = work.type, finishedOn = "2026-11-20",
            ratingObjective = 4, ratingPersonal = 5, sharedNote = note, visibility = visibility,
            createdAt = tick()
        ).also { shared += it }
    }

    private fun visible(entry: SharedEntryDto) = entry.author.pseudo == me.pseudo ||
        (
            entry.author.pseudo !in blocked &&
                (
                    entry.visibility == "public" ||
                        (entry.visibility == "friends" && entry.author.pseudo in myFriends)
                    )
            )

    private fun pageOf(rows: List<SharedEntryDto>, cursor: String?): SharedEntryPage {
        val sorted = rows.sortedByDescending { it.createdAt }
        val start = cursor?.toInt() ?: 0
        val page = sorted.drop(start).take(pageSize)
        return SharedEntryPage(
            page,
            if (start + page.size <
                sorted.size
            ) {
                "${start + page.size}"
            } else {
                null
            }
        )
    }

    private fun summary(pseudo: String) = UserSummary(
        pseudo,
        people[pseudo].orEmpty(),
        isFollowing =
        pseudo in following
    )

    /** Issue #146: `me/` unreachable (offline), or held until [meGate] completes. */
    var meDown = false
    var meGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    override suspend fun updateMe(body: MePatch): Me {
        calls += "patch-me"
        meGate?.await()
        if (meDown) throw IOException("offline")
        me = me.copy(
            defaultVisibility = body.defaultVisibility ?: me.defaultVisibility,
            workTypes = body.workTypes ?: me.workTypes,
            // Issue #166: saved whole, like the server (each type once, the missing ones after).
            workTypesOrder = body.workTypesOrder?.let { order ->
                val known = listOf("book", "film", "series", "video", "show")
                (order + known).distinct()
            } ?: me.workTypesOrder
        )
        return me
    }

    override suspend fun deleteAccount(body: DeleteAccountRequest): Response<Unit> {
        calls += "delete-account"
        if (!me.hasPassword) {
            if (!body.pseudo.equals(me.pseudo, ignoreCase = true)) {
                httpError(
                    400,
                    """{"detail":"Invalid input.","code":"invalid","errors":{"pseudo":["Type your pseudo."]}}"""
                )
            }
            return Response.success(204, Unit)
        }
        if (body.password != deletePassword) {
            httpError(
                400,
                """{"detail":"Invalid input.","code":"invalid","errors":{"password":["Wrong password."]}}"""
            )
        }
        return Response.success(204, Unit)
    }

    override suspend fun export(): ResponseBody {
        calls += "export"
        return exportBody.toResponseBody()
    }

    override suspend fun following() = following.sorted().map(::summary)

    override suspend fun followers() = followers.sorted().map(::summary)

    override suspend fun feed(type: String?, cursor: String?): SharedEntryPage {
        calls += "feed:${type ?: ""}:${cursor ?: ""}"
        return pageOf(
            shared.filter {
                it.author.pseudo in following &&
                    visible(it) &&
                    (type == null || it.workType == type)
            },
            cursor
        )
    }

    /** Community rankings served, by "type/period/by"; the calls are recorded. */
    val rankings = mutableMapOf<String, List<RankingRow>>()
    val rankingCalls = mutableListOf<String>()

    override suspend fun rankings(type: String, period: String, by: String): List<RankingRow> {
        rankingCalls += "$type/$period/$by"
        return rankings["$type/$period/$by"].orEmpty()
    }

    override suspend fun sharedEntry(id: String) = also { calls += "shared-entry:$id" }.let {
        shared.firstOrNull { it.id == id && visible(it) }
            ?: httpError(404, """{"detail":"Not found.","code":"not_found"}""")
    }

    override suspend fun workEntries(id: String, cursor: String?) =
        pageOf(shared.filter { it.work.id == id && visible(it) }, cursor)

    // ── Viewings (issue #139) ────────────────────────────────────────

    /** The server's viewings, by id; `author.pseudo == me.pseudo` for mine. */
    val viewings = linkedMapOf<String, ViewingDto>()
    val viewingWorks = mutableMapOf<String, String>()

    override suspend fun workViewings(id: String): List<ViewingDto> {
        calls += "viewings:$id"
        return viewings.values.filter { viewingWorks[it.id] == id }
            .groupBy { it.author.pseudo }.map { (_, rows) -> rows.maxBy { it.createdAt } }
            .sortedWith(compareBy<ViewingDto> { !it.isMine }.thenByDescending { it.createdAt })
    }

    override suspend fun putViewing(id: String, body: ViewingWrite): MyViewingDto {
        calls += "putViewing:$id"
        if (works[body.workId]?.type !in setOf("film", "series")) {
            throw HttpException(Response.error<Unit>(400, "{}".toResponseBody()))
        }
        val createdAt = viewings[id]?.createdAt ?: tick()
        viewings[id] = ViewingDto(id, AuthorDto(me.pseudo), body.platform, createdAt, isMine = true)
        viewingWorks[id] = body.workId
        return MyViewingDto(id, body.workId, body.platform, createdAt)
    }

    override suspend fun deleteViewing(id: String): Response<Unit> {
        calls += "deleteViewing:$id"
        viewings.remove(id) ?: return Response.error(404, "{}".toResponseBody())
        viewingWorks.remove(id)
        return Response.success(204, Unit)
    }

    override suspend fun searchUsers(query: String) = people.keys.filter {
        it.startsWith(query, ignoreCase = true) && it != me.pseudo
    }.sorted().map(::summary)

    override suspend fun user(pseudo: String): PublicProfile {
        if (pseudo != me.pseudo &&
            pseudo !in people
        ) {
            httpError(404, """{"detail":"Not found.","code":"not_found"}""")
        }
        val mine = shared.filter { it.author.pseudo == pseudo && visible(it) }
        return PublicProfile(
            pseudo = pseudo,
            bio = people[pseudo].orEmpty(),
            isFollowing = pseudo in following,
            isMe =
            pseudo == me.pseudo,
            followersCount = if (pseudo ==
                me.pseudo
            ) {
                followers.size
            } else if (pseudo in following) {
                1
            } else {
                0
            },
            followingCount = if (pseudo == me.pseudo) following.size else 0,
            isBlocked = pseudo in blocked,
            friendsCount = if (pseudo == me.pseudo) myFriends.size else 0,
            isFriend = pseudo in myFriends,
            friendRequest = when {
                pseudo in sentFriendRequests -> FRIEND_SENT
                friendRequests.any { it.sender.pseudo == pseudo } -> FRIEND_RECEIVED
                else -> FRIEND_NONE
            },
            entryCounts = EntryCounts(
                book = mine.count { it.workType == "book" },
                film = mine.count { it.workType == "film" },
                series = mine.count { it.workType == "series" }
            )
        )
    }

    override suspend fun userEntries(pseudo: String, type: String?, cursor: String?) = pageOf(
        shared.filter {
            it.author.pseudo == pseudo &&
                visible(it) &&
                (type == null || it.workType == type)
        },
        cursor
    )

    override suspend fun follow(pseudo: String): Response<Unit> {
        calls += "follow:$pseudo"
        return Response.success(if (following.add(pseudo)) 201 else 200, Unit)
    }

    override suspend fun unfollow(pseudo: String): Response<Unit> {
        calls += "unfollow:$pseudo"
        following.remove(pseudo)
        return Response.success(204, Unit)
    }

    /** SOC-8: who I blocked, and the reports sent. */
    val blocked = mutableSetOf<String>()
    val reports = mutableListOf<ReportRequest>()

    override suspend fun block(pseudo: String): Response<Unit> {
        calls += "block:$pseudo"
        following.remove(pseudo)
        followers.remove(pseudo)
        // SOC-11: a block ends the friendship and the requests in both directions.
        myFriends.remove(pseudo)
        sentFriendRequests.remove(pseudo)
        friendRequests.removeIf { it.sender.pseudo == pseudo }
        return Response.success(if (blocked.add(pseudo)) 201 else 200, Unit)
    }

    override suspend fun unblock(pseudo: String): Response<Unit> {
        calls += "unblock:$pseudo"
        blocked.remove(pseudo)
        return Response.success(204, Unit)
    }

    override suspend fun blocked() = blocked.sorted().map(::summary)

    override suspend fun report(body: ReportRequest): Response<Unit> {
        calls += "report:${body.pseudo ?: body.entryId ?: body.recommendationId}:${body.reason}"
        reports += body
        return Response.success(201, Unit)
    }

    // ── Recommendations (SOC-10) ─────────────────────────────────────

    val inbox = mutableListOf<RecommendationDto>()
    val recommended = mutableListOf<RecommendRequest>()

    /** (sender pseudo, work id) pairs already pending from me. */
    val pendingFromMe = mutableSetOf<Pair<String, String>>()

    fun recommendation(id: Long, sender: String, workId: String, message: String = "") =
        RecommendationDto(id, AuthorDto(sender), works.getValue(workId), message, tick()).also {
            inbox +=
                it
        }

    override suspend fun friends(work: String?): List<FriendDto> {
        calls += "friends:${work.orEmpty()}"
        return myFriends.filter { it !in blocked }.sorted()
            .map { FriendDto(it, alreadyRecommended = (it to work.orEmpty()) in pendingFromMe) }
    }

    /** Issue #170: the books my friends lent me, as `me/borrowed/` answers. */
    val borrowedLoans = mutableListOf<BorrowedLoanDto>()

    override suspend fun borrowed(): List<BorrowedLoanDto> {
        calls += "borrowed"
        return borrowedLoans.toList()
    }

    // ── Friends (SOC-11) ─────────────────────────────────────────────

    val myFriends = mutableSetOf<String>()
    val sentFriendRequests = mutableSetOf<String>()
    val friendRequests = mutableListOf<FriendRequestDto>()

    /** Declined my request less than 30 days ago: a new one is refused (`too_soon`). */
    val declinedRecently = mutableSetOf<String>()

    fun friendRequest(id: Long, sender: String) =
        FriendRequestDto(id, AuthorDto(sender), tick()).also { friendRequests += it }

    /** As the server does when a request is accepted: friends, following each other (SOC-11). */
    fun becomeFriends(pseudo: String) {
        myFriends += pseudo
        following += pseudo
        followers += pseudo
    }

    override suspend fun askFriend(pseudo: String): FriendState {
        calls += "friend:$pseudo"
        if (pseudo in declinedRecently) {
            httpError(
                400,
                """{"detail":"You cannot send a new friend request to this account yet.",""" +
                    """"code":"too_soon"}"""
            )
        }
        val theirs = friendRequests.firstOrNull { it.sender.pseudo == pseudo }
        if (theirs != null || pseudo in myFriends) {
            friendRequests.remove(theirs)
            becomeFriends(pseudo)
            return FriendState("friends")
        }
        sentFriendRequests += pseudo
        return FriendState("sent")
    }

    override suspend fun unfriend(pseudo: String): Response<Unit> {
        calls += "unfriend:$pseudo"
        sentFriendRequests.remove(pseudo)
        myFriends.remove(pseudo)
        return Response.success(204, Unit)
    }

    override suspend fun cancelFriendRequest(pseudo: String, cancel: String): FriendState {
        calls += "cancel-friend:$pseudo"
        sentFriendRequests.remove(pseudo)
        // Cancel only: a friendship accepted meanwhile stays.
        return FriendState(if (pseudo in myFriends) "friends" else "none")
    }

    override suspend fun friendRequests(): List<FriendRequestDto> {
        calls += "friend-requests"
        return friendRequests.sortedByDescending { it.createdAt }
    }

    override suspend fun friendRequestCount() = FriendRequestCount(friendRequests.size)

    override suspend fun acceptFriendRequest(id: Long) = answerFriend(id, accept = true)

    override suspend fun declineFriendRequest(id: Long) = answerFriend(id, accept = false)

    private fun answerFriend(id: Long, accept: Boolean): Response<Unit> {
        calls += "${if (accept) "accept-friend" else "decline-friend"}:$id"
        // Retrofit returns an error Response<Unit> (it does not throw) for these calls.
        val request = friendRequests.firstOrNull { it.id == id }
            ?: return Response.error(
                404,
                """{"detail":"Not found.","code":"not_found"}""".toResponseBody()
            )
        friendRequests.remove(request)
        if (accept) becomeFriends(request.sender.pseudo)
        return Response.success(204, Unit)
    }

    override suspend fun recommend(body: RecommendRequest): RecommendResult {
        calls += "recommend:${body.workId}:${body.recipients.joinToString(",")}"
        recommended += body
        body.recipients.forEach { pendingFromMe += it to body.workId }
        return RecommendResult(body.recipients.size)
    }

    /** SOC-12: entries whose share fails (offline, not on the server yet). */
    var shareFails = false

    override suspend fun shareEntry(id: String): ShareLinkDto {
        calls += "share:$id"
        if (shareFails) throw IOException("offline")
        return ShareLinkDto("https://vulubu.test/s/Ab3dEf7h/", "2027-01-29T00:00:00Z")
    }

    override suspend fun recommendations(): List<RecommendationDto> {
        calls += "recommendations"
        return inbox.filter { it.sender.pseudo !in blocked }.sortedByDescending { it.createdAt }
    }

    override suspend fun recommendationCount() = RecommendationCount(
        inbox.count {
            it.sender.pseudo !in
                blocked
        }
    )

    override suspend fun acceptRecommendation(id: Long) = answer("accept", id)

    override suspend fun declineRecommendation(id: Long) = answer("decline", id)

    private fun answer(kind: String, id: Long): Response<Unit> {
        calls += "$kind:$id"
        if (!inbox.removeIf {
                it.id == id
            }
        ) {
            httpError(404, """{"detail":"Not found.","code":"not_found"}""")
        }
        return Response.success(204, Unit)
    }

    override suspend fun adminStats(period: String): AdminStats =
        httpError(403, """{"detail":"Forbidden.","code":"permission_denied"}""")

    override suspend fun adminArtwork(type: String?, status: String?): List<MissingArtwork> =
        httpError(403, """{"detail":"Forbidden.","code":"permission_denied"}""")

    override suspend fun retryArtwork(workId: String): Response<Unit> =
        httpError(403, """{"detail":"Forbidden.","code":"permission_denied"}""")

    companion object {
        val EMPTY_DETAILS = JsonObject(emptyMap())

        fun candidate(id: String, workId: String? = null) = CandidateDto(
            type = "book",
            provider = "openlibrary",
            externalId = id,
            title = "Candidate $id",
            people = listOf("Someone"),
            year = 1965,
            workId = workId
        )
    }
}
