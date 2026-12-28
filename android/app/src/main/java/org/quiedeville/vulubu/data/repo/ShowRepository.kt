package org.quiedeville.vulubu.data.repo

import androidx.room.withTransaction
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.quiedeville.vulubu.core.api.CandidateDto
import org.quiedeville.vulubu.core.api.PerformanceDto
import org.quiedeville.vulubu.core.api.ShowDetailsFill
import org.quiedeville.vulubu.core.api.VenueDto
import org.quiedeville.vulubu.core.api.VulubuApi
import org.quiedeville.vulubu.core.api.VulubuJson
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.ShowRole
import org.quiedeville.vulubu.core.model.SyncState
import org.quiedeville.vulubu.core.model.Uuid7
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.PerformanceEntity
import org.quiedeville.vulubu.data.local.PerformanceWithVenue
import org.quiedeville.vulubu.data.local.VenueEntity
import org.quiedeville.vulubu.data.local.VulubuDatabase
import org.quiedeville.vulubu.data.local.WorkEntity
import org.quiedeville.vulubu.ui.show.PerformanceForm
import org.quiedeville.vulubu.ui.show.ShowForm
import org.quiedeville.vulubu.ui.show.VenueChoice

/**
 * Shows (issue #79): typed by hand and kept in Room first, with their venues and performances,
 * so that it works offline; the sync sends them (specifications.md § 6.3). The predictive
 * input needs the network: offline, or on any error, it simply proposes nothing.
 */
class ShowRepository(
    private val api: VulubuApi,
    private val db: VulubuDatabase,
    private val requestSync: () -> Unit
) {
    fun observePerformances(workId: String): Flow<List<PerformanceWithVenue>> =
        db.performances().observeOfWork(workId)

    /** OEU-16: names already typed for a role; empty offline. */
    suspend fun suggestNames(role: String, query: String): List<String> {
        if (query.trim().length < 2) return emptyList()
        return quietly { api.suggestNames(role, query.trim()).map { it.name } }
    }

    /** OEU-17: known venues by name, in a town if given; empty offline. */
    suspend fun searchVenues(query: String, city: String? = null): List<VenueDto> {
        if (query.trim().length < 2) return emptyList()
        return quietly { api.searchVenues(query.trim(), city?.trim()?.takeIf { it.isNotEmpty() }) }
    }

    private var draft: ShowForm? = null

    /** OEU-14: a DATAtourisme result made into screen 15's form, with the known venues named. */
    suspend fun prepare(candidate: CandidateDto): ShowForm {
        val known = mutableMapOf<String, VenueDto>()
        for (p in candidate.performances.distinctBy { it.venueId }) {
            val place = p.place ?: continue
            if (p.venueId == null ||
                place.insee == null ||
                place.latitude == null ||
                place.longitude == null
            ) {
                continue
            }
            // The search gives the venue's id only: its name comes from the same nearby lookup.
            nearby(place.insee!!, place.latitude!!, place.longitude!!)?.let { known[it.id] = it }
        }
        return ShowForm.fromCandidate(candidate, known)
    }

    private suspend fun nearby(insee: String, latitude: Double, longitude: Double): VenueDto? =
        try {
            api.nearbyVenue(insee, latitude, longitude).body()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    /** Hands a prepared form to screen 15, which takes it once. */
    fun offer(form: ShowForm) {
        draft = form
    }

    fun takeDraft(): ShowForm? = draft.also { draft = null }

    /** Creates the show, its new venues and its performances locally; returns the show's id. */
    suspend fun create(form: ShowForm): String {
        val id = Uuid7.next().toString()
        val zone = ZoneId.systemDefault().id
        val venues = form.kept.mapNotNull { it.venue }.distinctBy { it.id }
        db.withTransaction {
            db.works().upsert(
                WorkEntity(
                    id = id,
                    type = WorkType.SHOW.apiValue,
                    title = form.title.trim(),
                    synopsis = form.synopsis.trim(),
                    people = people(form),
                    detailsJson = VulubuJson.encodeToString(JsonObject.serializer(), details(form)),
                    syncState = SyncState.PENDING.value
                )
            )
            for (venue in venues) {
                // A known venue already stored stays as it is.
                if (venue.known && db.venues().get(venue.id) != null) continue
                db.venues().upsert(venue.toEntity())
            }
            db.performances().upsertAll(
                form.kept.map { p ->
                    PerformanceEntity(
                        id = p.id,
                        workId = id,
                        venueId = p.venue!!.id,
                        hall = p.hall.trim().takeIf { it.isNotEmpty() },
                        startsOn = p.date?.toString(),
                        startsAt = p.startsAt?.toString()?.let(::withSeconds),
                        endsAt = p.endsAt?.toString()?.let(::withSeconds),
                        timezone = p.timezone ?: zone,
                        syncState = SyncState.PENDING.value
                    )
                }
            )
        }
        requestSync()
        return id
    }

    /**
     * OEU-18: a performance added to a show already on the server, online only: its venue
     * first when new, then the performance; the show comes back with all its performances.
     * Returns the performance as the server has it (`code = already_exists` for a duplicate).
     */
    suspend fun addPerformance(workId: String, form: PerformanceForm): PerformanceDto {
        val venue = form.venue!!.toEntity()
        if (form.venue.known.not()) api.createVenue(venue.toWrite())
        val performance = PerformanceEntity(
            id = form.id,
            workId = workId,
            venueId = venue.id,
            hall = form.hall.trim().takeIf { it.isNotEmpty() },
            startsOn = form.date?.toString(),
            startsAt = form.startsAt?.toString()?.let(::withSeconds),
            endsAt = form.endsAt?.toString()?.let(::withSeconds),
            timezone = form.timezone ?: ZoneId.systemDefault().id,
            syncState = SyncState.SYNCED.value
        )
        val added = api.addPerformance(workId, performance.toWrite())
        db.storeWork(api.work(workId))
        return added
    }

    /** OEU-18: fills the empty credits, company or URL of a show in my list (online only). */
    suspend fun fillDetails(
        workId: String,
        names: Map<ShowRole, List<String>>,
        company: String,
        url: String
    ): WorkDto {
        val fields = mutableMapOf<String, JsonElement>()
        for ((role, list) in names) {
            val clean = list.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (clean.isNotEmpty()) fields[role.field] = JsonArray(clean.map(::JsonPrimitive))
        }
        company.trim().takeIf { it.isNotEmpty() }?.let { fields["company"] = JsonPrimitive(it) }
        url.trim().takeIf { it.isNotEmpty() }?.let { fields["url"] = JsonPrimitive(it) }
        val work = api.fillShowDetails(workId, ShowDetailsFill(JsonObject(fields)))
        db.storeWork(work)
        return work
    }

    private suspend fun <T> quietly(block: suspend () -> List<T>): List<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

    companion object {
        const val DATATOURISME_UUID = "datatourisme_uuid"
        const val DATATOURISME_PRODUCER = "datatourisme_producer"

        /** The details sent to the server: only the fields typed, the names of the kind. */
        fun details(form: ShowForm): JsonObject {
            val fields = mutableMapOf<String, JsonElement>()
            form.kind?.let { fields["kind"] = JsonPrimitive(it.apiValue) }
            for (role in ShowRole.entries) {
                val names = form.namesOf(role)
                if (names.isNotEmpty()) fields[role.field] = JsonArray(names.map(::JsonPrimitive))
            }
            form.company.trim().takeIf { it.isNotEmpty() }?.let {
                fields["company"] =
                    JsonPrimitive(it)
            }
            form.durationMinutes?.let { fields["duration_minutes"] = JsonPrimitive(it) }
            form.url.trim().takeIf { it.isNotEmpty() }?.let { fields["url"] = JsonPrimitive(it) }
            // Kept here until the sync, which sends the record apart (the server checks it).
            form.datatourismeUuid?.let { fields[DATATOURISME_UUID] = JsonPrimitive(it) }
            form.producer?.let { fields[DATATOURISME_PRODUCER] = JsonPrimitive(it) }
            return JsonObject(fields)
        }

        /** As the server: the first role filled (performers, playwrights…), else the company. */
        fun people(form: ShowForm): List<String> {
            val order =
                listOf(ShowRole.PERFORMERS, ShowRole.PLAYWRIGHTS, ShowRole.DIRECTORS, ShowRole.CAST)
            return order.map(form::namesOf).firstOrNull { it.isNotEmpty() }
                ?: listOfNotNull(form.company.trim().takeIf { it.isNotEmpty() })
        }

        /** "20:30" → "20:30:00": the shape the server sends back. */
        private fun withSeconds(time: String) = if (time.length == 5) "$time:00" else time

        private fun VenueChoice.toEntity() = VenueEntity(
            id = id,
            name = name.trim(),
            streetAddress = streetAddress.trim().takeIf { it.isNotEmpty() },
            postalCode = postalCode.trim().uppercase().takeIf { it.isNotEmpty() },
            city = city.trim().takeIf { it.isNotEmpty() },
            website = website.trim().takeIf { it.isNotEmpty() },
            insee = insee,
            latitude = latitude,
            longitude = longitude,
            // A known venue comes from the server; a new one waits for the sync.
            syncState = if (known) SyncState.SYNCED.value else SyncState.PENDING.value
        )
    }
}
