package org.quiedeville.vulubu.data.repo

import kotlinx.serialization.json.JsonObject
import org.quiedeville.vulubu.core.api.EntryDto
import org.quiedeville.vulubu.core.api.EntryWrite
import org.quiedeville.vulubu.core.api.VulubuJson
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.SyncState
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.local.WorkEntity

fun WorkDto.toEntity(localArtwork: String? = null) = WorkEntity(
    id = id,
    type = type,
    title = title,
    originalTitle = originalTitle,
    year = year,
    people = people,
    detailsJson = VulubuJson.encodeToString(JsonObject.serializer(), details),
    artworkStatus = artwork.status,
    artworkUrl = artwork.url,
    thumbnailUrl = artwork.thumbnailUrl,
    localArtwork = localArtwork,
    syncState = SyncState.SYNCED.value
)

fun EntryDto.toEntity() = EntryEntity(
    id = id,
    workId = work.id,
    workType = workType,
    finishedOn = finishedOn,
    status = status,
    ratingObjective = ratingObjective,
    ratingPersonal = ratingPersonal,
    review = review,
    sharedNote = sharedNote,
    quote = quote,
    visibility = visibility,
    bookFormat = bookFormat,
    medium = medium,
    languageVersion = languageVersion,
    seasonsWatched = seasonsWatched,
    topRank = topRank,
    updatedAt = updatedAt,
    syncState = SyncState.SYNCED.value
)

fun EntryEntity.toWrite(tags: List<String>) = EntryWrite(
    workId = workId,
    finishedOn = finishedOn,
    status = status,
    ratingObjective = ratingObjective,
    ratingPersonal = ratingPersonal,
    review = review,
    sharedNote = sharedNote,
    quote = quote,
    visibility = visibility,
    bookFormat = bookFormat,
    medium = medium,
    languageVersion = languageVersion,
    seasonsWatched = seasonsWatched?.takeIf { it.isNotEmpty() },
    topRank = topRank,
    tags = tags
)
