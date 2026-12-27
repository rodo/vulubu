package org.quiedeville.vulubu.data.repo

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.quiedeville.vulubu.core.api.DeleteAccountRequest
import org.quiedeville.vulubu.core.api.Me
import org.quiedeville.vulubu.core.api.MePatch
import org.quiedeville.vulubu.core.api.ReportRequest
import org.quiedeville.vulubu.core.api.SharedEntryPage
import org.quiedeville.vulubu.core.api.VulubuApi
import org.quiedeville.vulubu.core.auth.SecureTokenStore
import retrofit2.HttpException

/** SOC-1 to SOC-4 and the profile settings: network only, nothing kept in Room. */
class SocialRepository(
    private val api: VulubuApi,
    private val tokens: SecureTokenStore,
    private val onAccountDeleted: suspend () -> Unit
) {
    suspend fun feed(type: String?, cursor: String?): SharedEntryPage = api.feed(type, cursor)

    suspend fun workEntries(workId: String, cursor: String?) = api.workEntries(workId, cursor)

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

    /** SOC-8: blocking ends the follows in both directions (done by the server). */
    suspend fun setBlocked(pseudo: String, block: Boolean) {
        val response = if (block) api.block(pseudo) else api.unblock(pseudo)
        if (!response.isSuccessful) throw HttpException(response)
    }

    suspend fun blocked() = api.blocked()

    suspend fun report(request: ReportRequest) {
        val response = api.report(request)
        if (!response.isSuccessful) throw HttpException(response)
    }

    suspend fun me(): Me = api.me().also(::remember)

    suspend fun updateMe(patch: MePatch): Me = api.updateMe(patch).also(::remember)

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
    }
}
