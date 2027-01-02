package org.quiedeville.vulubu.ui.entry

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import org.quiedeville.vulubu.core.api.VulubuJson
import org.quiedeville.vulubu.core.model.BookFormat
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.LanguageVersion
import org.quiedeville.vulubu.core.model.Medium
import org.quiedeville.vulubu.core.model.Seasons
import org.quiedeville.vulubu.core.model.StreamingPlatform
import org.quiedeville.vulubu.core.model.Visibility
import org.quiedeville.vulubu.core.model.WorkDetails
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.core.model.fromApi
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.local.PerformanceWithVenue
import org.quiedeville.vulubu.data.local.WorkEntity
import org.quiedeville.vulubu.data.repo.EntryRepository

/** The fields of the entry form (FIC-1, FIC-3, FIC-5, FIC-7). */
data class EntryForm(
    /** Empty by default, never pre-filled (decision 16); always empty when planned. */
    val finishedOn: LocalDate? = null,
    val status: EntryStatus = EntryStatus.PLANNED,
    val ratingObjective: Int? = null,
    val ratingPersonal: Int? = null,
    val review: String = "",
    val sharedNote: String = "",
    val quote: String = "",
    val visibility: Visibility = Visibility.PRIVATE,
    val bookFormat: BookFormat? = null,
    val medium: Medium? = null,
    /**
     * Issue #139: with the streaming medium, the platform of a new viewing added on save.
     * Not a field of the entry: empty each time the form opens.
     */
    val platform: StreamingPlatform? = null,
    val languageVersion: LanguageVersion? = null,
    val seasons: String = "",
    /** Issue #79: the performance of the show I saw; null for the other types. */
    val performanceId: String? = null,
    val tags: String = ""
) {
    fun tagList(): List<String> {
        val seen = mutableSetOf<String>()
        return tags.split(',')
            .map { it.trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotEmpty() && seen.add(it.lowercase()) }
    }
}

data class EntryFormState(
    val loaded: Boolean = false,
    val work: WorkEntity? = null,
    val form: EntryForm = EntryForm(),
    val saved: String? = null,
    val existingTags: List<String> = emptyList(),
    /** Issue #79: the show's performances to choose from. */
    val performances: List<PerformanceWithVenue> = emptyList()
) {
    val type: WorkType? get() = work?.let { WorkType.fromApiValue(it.type) }

    val seasonCount: Int? get() = work?.let {
        (
            WorkDetails.parse(
                WorkType.SERIES,
                VulubuJson.decodeFromString(JsonObject.serializer(), it.detailsJson)
            ) as WorkDetails.Series
            )
            .seasonCount
    }?.takeIf { type == WorkType.SERIES }

    val seasonsValid: Boolean get() = Seasons.parse(form.seasons, seasonCount) != null

    val tagsValid: Boolean get() = form.tagList().let { tags ->
        tags.size <= MAX_TAGS &&
            tags.all { it.length <= MAX_TAG }
    }

    val canSave: Boolean
        get() = loaded &&
            work != null &&
            form.finishedOn?.isAfter(LocalDate.now()) != true &&
            form.review.length <= MAX_REVIEW &&
            form.sharedNote.length <= MAX_REVIEW &&
            form.quote.length <= MAX_QUOTE &&
            seasonsValid &&
            tagsValid

    companion object {
        const val MAX_REVIEW = 5000
        const val MAX_QUOTE = 500
        const val MAX_TAGS = 20
        const val MAX_TAG = 50
    }
}

class EntryFormViewModel(
    private val entries: EntryRepository,
    private val defaultVisibility: String,
    private val entryId: String?,
    private val workId: String?
) : ViewModel() {
    private val _state = MutableStateFlow(EntryFormState())
    val state: StateFlow<EntryFormState> = _state
    private var existing: EntryEntity? = null

    init {
        viewModelScope.launch {
            val tags = entries.observeTags().first()
            val entry = entryId?.let { entries.get(it) }
            existing = entry
            val work = (entry?.workId ?: workId)?.let { entries.getWork(it) }
            val form = if (entry != null) {
                EntryForm(
                    finishedOn = entry.finishedOn?.let(LocalDate::parse),
                    status = fromApi<EntryStatus>(entry.status) ?: EntryStatus.PLANNED,
                    ratingObjective = entry.ratingObjective,
                    ratingPersonal = entry.ratingPersonal,
                    review = entry.review,
                    sharedNote = entry.sharedNote,
                    quote = entry.quote,
                    visibility = fromApi<Visibility>(entry.visibility) ?: Visibility.PRIVATE,
                    bookFormat = fromApi<BookFormat>(entry.bookFormat),
                    medium = fromApi<Medium>(entry.medium),
                    languageVersion = fromApi<LanguageVersion>(entry.languageVersion),
                    seasons = Seasons.format(entry.seasonsWatched.orEmpty()),
                    performanceId = entry.performanceId,
                    tags = entries.observe(entry.id).first()?.tags?.joinToString(", ") {
                        it.label
                    }.orEmpty()
                )
            } else {
                EntryForm(visibility = fromApi<Visibility>(defaultVisibility) ?: Visibility.PRIVATE)
            }
            val performances = if (work?.type == WorkType.SHOW.apiValue) {
                entries.performancesOf(work.id)
            } else {
                emptyList()
            }
            // Screen 15: a new entry on a show with a single performance starts on it.
            val chosen = if (entry == null && performances.size == 1) {
                form.copy(performanceId = performances.single().performance.id)
            } else {
                form
            }
            _state.value = EntryFormState(
                loaded = true,
                work = work,
                form = chosen,
                existingTags = tags,
                performances = performances
            )
        }
    }

    fun edit(transform: (EntryForm) -> EntryForm) {
        _state.update { state ->
            val edited = transform(state.form)
            // Issue #139: another medium clears the platform.
            val form = if (edited.medium ==
                Medium.STREAMING
            ) {
                edited
            } else {
                edited.copy(platform = null)
            }
            // A work still to read or watch has no end date.
            state.copy(
                form = if (form.status ==
                    EntryStatus.PLANNED
                ) {
                    form.copy(finishedOn = null)
                } else {
                    form
                }
            )
        }
    }

    fun save() {
        val state = _state.value
        if (!state.canSave) return
        val work = state.work ?: return
        val type = state.type ?: return
        val form = state.form
        val entry = EntryEntity(
            id = existing?.id ?: entries.newId(),
            workId = work.id,
            workType = type.apiValue,
            finishedOn = form.finishedOn?.takeIf { form.status != EntryStatus.PLANNED }?.toString(),
            status = form.status.apiValue,
            ratingObjective = form.ratingObjective,
            ratingPersonal = form.ratingPersonal,
            review = form.review.trim(),
            sharedNote = form.sharedNote.trim(),
            quote = form.quote.trim(),
            visibility = form.visibility.apiValue,
            // Only the fields of the work's type (docs/data-model.md § 6.1).
            bookFormat = form.bookFormat?.takeIf { type == WorkType.BOOK }?.apiValue,
            medium = form.medium?.takeIf { type != WorkType.BOOK && type in it.types }?.apiValue,
            languageVersion = form.languageVersion?.takeIf { type != WorkType.BOOK }?.apiValue,
            seasonsWatched = if (type ==
                WorkType.SERIES
            ) {
                Seasons.parse(form.seasons, state.seasonCount)?.takeIf { it.isNotEmpty() }
            } else {
                null
            },
            performanceId = form.performanceId?.takeIf { type == WorkType.SHOW },
            topRank = existing?.topRank,
            latestViewing = existing?.latestViewing,
            updatedAt = existing?.updatedAt
        )
        viewModelScope.launch {
            val viewing = form.platform?.takeIf {
                form.medium == Medium.STREAMING && type in StreamingPlatform.TYPES
            }
            entries.save(entry, form.tagList(), viewing)
            _state.update { it.copy(saved = entry.id) }
        }
    }
}
