package org.quiedeville.vulubu.data.repo

import kotlinx.serialization.json.JsonObject
import org.quiedeville.vulubu.core.api.BorrowedLoanDto
import org.quiedeville.vulubu.core.api.EntryDto
import org.quiedeville.vulubu.core.api.EntryWrite
import org.quiedeville.vulubu.core.api.LoanDto
import org.quiedeville.vulubu.core.api.LoanWrite
import org.quiedeville.vulubu.core.api.PerformanceDto
import org.quiedeville.vulubu.core.api.PerformanceWrite
import org.quiedeville.vulubu.core.api.VenueDto
import org.quiedeville.vulubu.core.api.VenueWrite
import org.quiedeville.vulubu.core.api.VulubuJson
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.SyncState
import org.quiedeville.vulubu.data.local.BorrowedLoanEntity
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.local.LoanEntity
import org.quiedeville.vulubu.data.local.PerformanceEntity
import org.quiedeville.vulubu.data.local.VenueEntity
import org.quiedeville.vulubu.data.local.WorkEntity

fun WorkDto.toEntity(localArtwork: String? = null) = WorkEntity(
    id = id,
    type = type,
    title = title,
    originalTitle = originalTitle,
    year = year,
    synopsis = synopsis,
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
    performanceId = performanceId,
    latestViewing = latestViewing,
    updatedAt = updatedAt,
    syncState = SyncState.SYNCED.value
)

/** [loans]: a book's loans (FIC-8), all of them; null for the other types. */
fun EntryEntity.toWrite(tags: List<String>, loans: List<LoanEntity>? = null) = EntryWrite(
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
    performanceId = performanceId,
    tags = tags,
    loans = loans?.map { it.toWrite() }
)

fun LoanEntity.toWrite() = LoanWrite(
    id = id,
    borrower = borrowerPseudo,
    lentOn = lentOn,
    returnedOn = returnedOn
)

fun LoanDto.toEntity(entryId: String) = LoanEntity(
    id = id,
    entryId = entryId,
    borrowerPseudo = borrower?.pseudo,
    borrowerAvatarUrl = borrower?.avatarUrl,
    lentOn = lentOn,
    returnedOn = returnedOn
)

fun BorrowedLoanDto.toEntity() = BorrowedLoanEntity(
    id = id,
    workId = work.id,
    lenderPseudo = lender?.pseudo,
    lenderAvatarUrl = lender?.avatarUrl,
    lentOn = lentOn,
    returnedOn = returnedOn
)

fun VenueDto.toEntity() = VenueEntity(
    id = id,
    name = name,
    streetAddress = streetAddress,
    postalCode = postalCode,
    city = city,
    insee = insee,
    country = country,
    latitude = latitude,
    longitude = longitude,
    website = website,
    datatourismeUuid = datatourismeUuid,
    syncState = SyncState.SYNCED.value
)

fun VenueEntity.toWrite() = VenueWrite(
    id = id,
    name = name,
    streetAddress = streetAddress,
    postalCode = postalCode,
    city = city,
    insee = insee,
    country = country,
    latitude = latitude,
    longitude = longitude,
    website = website
)

fun PerformanceDto.toEntity(workId: String) = PerformanceEntity(
    id = id,
    workId = workId,
    venueId = venue.id,
    hall = hall,
    startsOn = startsOn,
    startsAt = startsAt,
    endsAt = endsAt,
    timezone = timezone,
    canceled = canceled,
    syncState = SyncState.SYNCED.value
)

fun PerformanceEntity.toWrite() = PerformanceWrite(
    id = id,
    venueId = venueId,
    hall = hall,
    startsOn = startsOn,
    startsAt = startsAt,
    endsAt = endsAt,
    timezone = timezone
)
