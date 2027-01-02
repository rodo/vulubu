package org.quiedeville.vulubu.data.repo

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.quiedeville.vulubu.core.api.DeleteAccountRequest
import org.quiedeville.vulubu.core.api.Me
import org.quiedeville.vulubu.core.api.MePatch
import org.quiedeville.vulubu.core.api.RecommendRequest
import org.quiedeville.vulubu.core.api.RecommendationDto
import org.quiedeville.vulubu.core.api.ReportRequest
import org.quiedeville.vulubu.core.api.SharedEntryPage
import org.quiedeville.vulubu.core.api.VulubuApi
import org.quiedeville.vulubu.core.auth.SecureTokenStore
import org.quiedeville.vulubu.core.model.WorkType
import retrofit2.HttpException

/** SOC-1 to SOC-4 and the profile settings: network only, nothing kept in Room. */
class SocialRepository(
    private val api: VulubuApi,
    private val tokens: SecureTokenStore,
    private val onAccountDeleted: suspend () -> Unit
) {
    private val workTypesSending = Mutex()

    suspend fun feed(type: String?, cursor: String?): SharedEntryPage = api.feed(type, cursor)

    private val _pendingRecommendations = MutableStateFlow(0)

    /** SOC-10: the badge of the Feed tab and of the inbox icon. */
    val pendingRecommendations: StateFlow<Int> = _pendingRecommendations

    /** Refreshes the badge; offline, it keeps its last value. */
    suspend fun refreshPendingRecommendations() {
        try {
            _pendingRecommendations.value = api.recommendationCount().pending
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline or logged out: the badge keeps its last value.
        }
    }

    suspend fun friends(workId: String) = api.friends(workId)

    /** SOC-11: my friends (the list opened by the count on my profile). */
    suspend fun myFriends() = api.friends()

    private val _friendshipChanges = MutableStateFlow(0)

    /**
     * SOC-11: bumped by every friendship change made on this phone (ask, accept, end, block),
     * so that the screens that loaded friends earlier (my profile's count, my friends) reload.
     */
    val friendshipChanges: StateFlow<Int> = _friendshipChanges

    private fun friendshipChanged() {
        _friendshipChanges.value += 1
    }

    private val _pendingFriendRequests = MutableStateFlow(0)

    /** SOC-11: the badge of the Profile tab and of the requests icon (no push). */
    val pendingFriendRequests: StateFlow<Int> = _pendingFriendRequests

    /** Refreshes the badge; offline, it keeps its last value. */
    suspend fun refreshPendingFriendRequests() {
        try {
            _pendingFriendRequests.value = api.friendRequestCount().pending
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline or logged out: the badge keeps its last value.
        }
    }

    /** Both badges (no push): when the app comes back, and on a sync asked by hand. */
    suspend fun refreshBadges() {
        refreshPendingRecommendations()
        refreshPendingFriendRequests()
    }

    suspend fun friendRequests() =
        api.friendRequests().also { _pendingFriendRequests.value = it.size }

    suspend fun acceptFriendRequest(id: Long) {
        answeredRequest(api.acceptFriendRequest(id))
        friendshipChanged()
    }

    suspend fun declineFriendRequest(id: Long) = answeredRequest(api.declineFriendRequest(id))

    /**
     * A 404 means the request is no longer pending (answered from the sender's page, or by a
     * second tap): it is gone all the same, so the badge is read again instead of failing.
     */
    private suspend fun answeredRequest(response: retrofit2.Response<Unit>) {
        when {
            response.isSuccessful ->
                _pendingFriendRequests.value = (_pendingFriendRequests.value - 1).coerceAtLeast(0)
            response.code() == 404 -> refreshPendingFriendRequests()
            else -> throw HttpException(response)
        }
    }

    /** SOC-11: `sent`, or `friends` when they had already asked me (my request accepts theirs). */
    suspend fun askFriend(pseudo: String): String = api.askFriend(pseudo).state.also { state ->
        if (state == "friends") {
            // Their request was accepted by mine: one less in the badge.
            friendshipChanged()
            refreshPendingFriendRequests()
        }
    }

    /** SOC-11: cancels my pending request only: `none`, or `friends` if they accepted meanwhile. */
    suspend fun cancelFriendRequest(pseudo: String): String = api.cancelFriendRequest(pseudo).state

    /** SOC-11: ends the friendship (after a confirmation); the follows stay. */
    suspend fun unfriend(pseudo: String) {
        val response = api.unfriend(pseudo)
        if (!response.isSuccessful) throw HttpException(response)
        friendshipChanged()
    }

    suspend fun recommend(workId: String, recipients: List<String>, message: String) =
        api.recommend(RecommendRequest(workId, recipients, message.trim())).sent

    /**
     * Accepted on this phone by saving an entry: the server learns it when the entry syncs.
     * Until then the inbox hides them.
     */
    private val acceptedHere = mutableSetOf<Long>()

    /**
     * SOC-12: a new public link to the work of one of my entries, or null when it cannot be made
     * (offline, entry not on the server yet, throttled): the message then goes without it.
     */
    suspend fun shareLink(entryId: String): String? = try {
        api.shareEntry(entryId).url
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    suspend fun recommendations(): List<RecommendationDto> =
        api.recommendations().filter { it.id !in acceptedHere }
            .also { _pendingRecommendations.value = it.size }

    /** An entry was saved from the inbox's Accept. */
    fun acceptedByEntry(id: Long) {
        if (acceptedHere.add(id)) {
            _pendingRecommendations.value = (_pendingRecommendations.value - 1).coerceAtLeast(0)
        }
    }

    suspend fun acceptRecommendation(id: Long) = answered(api.acceptRecommendation(id))

    suspend fun declineRecommendation(id: Long) = answered(api.declineRecommendation(id))

    private fun answered(response: retrofit2.Response<Unit>) {
        if (!response.isSuccessful) throw HttpException(response)
        _pendingRecommendations.value = (_pendingRecommendations.value - 1).coerceAtLeast(0)
    }

    suspend fun workEntries(workId: String, cursor: String?) = api.workEntries(workId, cursor)

    /** Issue #139: the latest viewing of each person I may see. */
    suspend fun workViewings(workId: String) = api.workViewings(workId)

    suspend fun sharedEntry(id: String) = api.sharedEntry(id)

    suspend fun rankings(type: String, period: String, by: String) = api.rankings(type, period, by)

    suspend fun userEntries(pseudo: String, type: String?, cursor: String?) =
        api.userEntries(pseudo, type, cursor)

    suspend fun user(pseudo: String) = api.user(pseudo)

    suspend fun work(id: String) = api.work(id)

    suspend fun search(query: String) = api.searchUsers(query.trim())

    suspend fun following() = api.following()

    suspend fun followers() = api.followers()

    suspend fun setFollowing(pseudo: String, follow: Boolean) {
        val response = if (follow) api.follow(pseudo) else api.unfollow(pseudo)
        if (!response.isSuccessful) throw HttpException(response)
    }

    /**
     * SOC-8: blocking ends the follows in both directions (done by the server), and also the
     * friendship and the friend requests between us (SOC-11).
     */
    suspend fun setBlocked(pseudo: String, block: Boolean) {
        val response = if (block) api.block(pseudo) else api.unblock(pseudo)
        if (!response.isSuccessful) throw HttpException(response)
        if (block) {
            friendshipChanged()
            refreshPendingFriendRequests()
        }
    }

    suspend fun blocked() = api.blocked()

    suspend fun report(request: ReportRequest) {
        val response = api.report(request)
        if (!response.isSuccessful) throw HttpException(response)
    }

    suspend fun me(): Me = api.me().also(::remember)

    suspend fun updateMe(patch: MePatch): Me = api.updateMe(patch).also(::remember)

    /**
     * Issue #146: my choice of kinds of works, shown at once (offline too); sent to the server,
     * or kept pending and sent again by [refreshWorkTypes]. [first]: the carousel's answer.
     *
     * One send at a time, and only the latest choice is sent or settled: quick taps on the
     * switches never bring back an older choice nor drop a pending one.
     */
    suspend fun chooseWorkTypes(types: Collection<WorkType>, first: Boolean = false) {
        val values = WorkType.entries.filter { it in types }.map { it.apiValue }
        require(values.isNotEmpty()) { "at least one kind of work" }
        tokens.chooseWorkTypes(values, pending = true, first = first)
        workTypesSending.withLock { sendWorkTypes(values) }
    }

    private suspend fun sendWorkTypes(values: List<String>) {
        if (tokens.workTypes.value != values) return // a newer choice is sent after this one
        val me = try {
            api.updateMe(MePatch(workTypes = values))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return // offline: sent again later
        }
        if (tokens.workTypes.value == values) {
            tokens.chooseWorkTypes(me.workTypes ?: values, pending = false)
        }
    }

    /**
     * Issue #166: my new order of the kinds of works, shown at once (offline too), then sent; a
     * type this app does not know (newer server) keeps its place in the order saved.
     */
    suspend fun chooseWorkTypesOrder(order: List<WorkType>) {
        val values = mergedOrder(order.map { it.apiValue }, tokens.workTypesOrder.value)
        tokens.chooseWorkTypesOrder(values, pending = true)
        workTypesSending.withLock { sendWorkTypesOrder(values) }
    }

    private suspend fun sendWorkTypesOrder(values: List<String>) {
        if (tokens.workTypesOrder.value != values) return // a newer order is sent after this one
        val me = try {
            api.updateMe(MePatch(workTypesOrder = values))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return // offline: sent again later
        }
        if (tokens.workTypesOrder.value == values) {
            tokens.chooseWorkTypesOrder(me.workTypesOrder ?: values, pending = false)
        }
    }

    /**
     * At app open: sends a choice made offline, else reads the account's (the carousel waits for
     * it). Issue #166: an order chosen offline is sent too.
     */
    suspend fun refreshWorkTypes() {
        try {
            tokens.workTypesOrder.value?.takeIf { tokens.workTypesOrderPending }?.let { order ->
                workTypesSending.withLock { sendWorkTypesOrder(order) }
            }
            val pending = tokens.workTypes.value
            if (tokens.workTypesPending && pending != null) {
                // The carousel's answer gives way to a choice made meanwhile elsewhere.
                val server = if (tokens.workTypesFirst) api.me() else null
                val chosen = server?.workTypes
                if (chosen != null) {
                    tokens.chooseWorkTypes(chosen, pending = false)
                    remember(server)
                } else {
                    workTypesSending.withLock { sendWorkTypes(pending) }
                }
            } else {
                me()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // offline: the last known choice stays
        }
    }

    /** CPT-6: writes the JSON export into the document the user picked. */
    suspend fun exportTo(resolver: ContentResolver, uri: Uri) {
        val body = api.export()
        withContext(Dispatchers.IO) {
            body.use { b ->
                resolver.openOutputStream(uri)?.use { out -> b.byteStream().copyTo(out) }
                    ?: error("Cannot write $uri")
            }
        }
    }

    /** CPT-6: `confirmation` is the password, or the pseudo for an account without password. */
    suspend fun deleteAccount(confirmation: String, hasPassword: Boolean = true) {
        val body = if (hasPassword) {
            DeleteAccountRequest(password = confirmation)
        } else {
            DeleteAccountRequest(pseudo = confirmation)
        }
        val response = api.deleteAccount(body)
        if (!response.isSuccessful) throw HttpException(response)
        tokens.clear()
        onAccountDeleted()
    }

    private fun remember(me: Me) {
        tokens.pseudo = me.pseudo
        tokens.defaultVisibility = me.defaultVisibility
        tokens.rememberWorkTypes(me.workTypes)
        tokens.rememberWorkTypesOrder(me.workTypesOrder)
    }
}

/**
 * Issue #166: [mine] (the types this app knows, reordered) take the places of the known types in
 * the [saved] order (the catalogue's when null); the others keep theirs.
 */
internal fun mergedOrder(mine: List<String>, saved: List<String>?): List<String> {
    val known = WorkType.entries.map { it.apiValue }
    val full = saved?.ifEmpty { null } ?: known
    val queue = ArrayDeque(mine)
    val merged = full.map { if (it in known) queue.removeFirstOrNull() ?: it else it }
    return (merged + queue).distinct()
}
