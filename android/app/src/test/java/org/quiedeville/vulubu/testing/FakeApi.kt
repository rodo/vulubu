package org.quiedeville.vulubu.testing

import java.time.Instant
import kotlinx.serialization.json.JsonObject
import okhttp3.ResponseBody.Companion.toResponseBody
import org.quiedeville.vulubu.core.api.AppVersion
import org.quiedeville.vulubu.core.api.CandidateDto
import org.quiedeville.vulubu.core.api.EmailRequest
import org.quiedeville.vulubu.core.api.EntryDto
import org.quiedeville.vulubu.core.api.EntryWrite
import org.quiedeville.vulubu.core.api.ExternalWorkRequest
import org.quiedeville.vulubu.core.api.LoginRequest
import org.quiedeville.vulubu.core.api.LookupResult
import org.quiedeville.vulubu.core.api.ManualWorkRequest
import org.quiedeville.vulubu.core.api.Me
import org.quiedeville.vulubu.core.api.RefreshRequest
import org.quiedeville.vulubu.core.api.RegisterRequest
import org.quiedeville.vulubu.core.api.SyncPage
import org.quiedeville.vulubu.core.api.TokenPair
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
        deleted: Boolean = false
    ): EntryDto {
        val work = works.getValue(workId)
        return EntryDto(
            id = id, work = work, workType = work.type, finishedOn = "2026-11-30",
            ratingObjective = rating,
            ratingPersonal = rating, updatedAt = tick(), deleted = deleted, tags = listOf("polar")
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

    override suspend fun me() =
        Me("reader@example.org", true, "reader", defaultVisibility = "followers")

    override suspend fun lookup(
        type: String,
        query: String?,
        author: String?,
        isbn: String?
    ): LookupResult {
        calls += "lookup:$type:${query ?: ""}:${isbn ?: ""}"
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

    override suspend fun createManualWork(body: ManualWorkRequest): WorkDto {
        calls += "createManual:${body.id}"
        manualWorkAnswer?.let { return works.getValue(it) }
        return WorkDto(
            id = body.id,
            type = body.type,
            title = body.title,
            details = body.details
        ).also {
            works[it.id] =
                it
        }
    }

    override suspend fun work(id: String) =
        works[id] ?: httpError(404, """{"detail":"Not found.","code":"not_found"}""")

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

    override suspend fun putEntry(id: String, body: EntryWrite): EntryDto {
        calls += "put:$id"
        if (id in
            refusedEntries
        ) {
            httpError(400, """{"detail":"The rating must be 0 to 5.","code":"invalid"}""")
        }
        val work =
            works[body.workId] ?: httpError(400, """{"detail":"Unknown work.","code":"invalid"}""")
        return EntryDto(
            id = id, work = work, workType = work.type, finishedOn = body.finishedOn,
            status = body.status,
            ratingObjective = body.ratingObjective, ratingPersonal = body.ratingPersonal,
            review = body.review, quote = body.quote, visibility = body.visibility,
            bookFormat = body.bookFormat, medium = body.medium,
            languageVersion = body.languageVersion, seasonsWatched = body.seasonsWatched,
            tags = body.tags.sortedBy { it.lowercase() }, updatedAt = tick()
        ).also { entries[id] = it }
    }

    override suspend fun deleteEntry(id: String): Response<Unit> {
        calls += "delete:$id"
        val entry = entries[id] ?: return Response.error(404, "{}".toResponseBody())
        entries[id] = entry.copy(deleted = true, updatedAt = tick())
        return Response.success(204, Unit)
    }

    override suspend fun appVersion() = AppVersion(1, "0.1.0")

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
