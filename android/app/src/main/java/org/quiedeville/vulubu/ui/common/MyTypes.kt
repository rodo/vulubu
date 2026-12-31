package org.quiedeville.vulubu.ui.common

import androidx.compose.runtime.compositionLocalOf
import org.quiedeville.vulubu.core.model.WorkType

/**
 * Issue #146: the kinds of works of my vulubu, in the catalogue's order: every type until I
 * choose. Every list of types (my entries, add, feed, pages, rankings, stats) shows these only.
 */
fun myTypes(stored: List<String>?): List<WorkType> =
    stored?.let { values -> WorkType.entries.filter { it.apiValue in values } }?.ifEmpty { null }
        ?: WorkType.entries.toList()

val LocalMyTypes = compositionLocalOf { WorkType.entries.toList() }
