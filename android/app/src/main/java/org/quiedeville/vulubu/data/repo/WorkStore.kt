package org.quiedeville.vulubu.data.repo

import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.VulubuDatabase

/**
 * Keeps a work from the server, with its local artwork; a show's performances and their venues
 * with it, and the performances the server no longer lists go (the pending ones stay).
 * Call it in a transaction.
 */
suspend fun VulubuDatabase.storeWork(work: WorkDto) {
    works().upsert(work.toEntity(works().get(work.id)?.localArtwork))
    if (work.type != WorkType.SHOW.apiValue) return
    venues().upsertAll(work.performances.map { it.venue.toEntity() }.distinctBy { it.id })
    performances().upsertAll(work.performances.map { it.toEntity(work.id) })
    performances().deleteSyncedExcept(work.id, work.performances.map { it.id })
}
