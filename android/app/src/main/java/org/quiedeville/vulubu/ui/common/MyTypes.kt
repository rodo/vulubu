package org.quiedeville.vulubu.ui.common

import androidx.compose.runtime.compositionLocalOf
import org.quiedeville.vulubu.core.model.WorkType

/**
 * Issue #166: every type in my order ([order], API values; null for the catalogue's). A type the
 * app does not know is left out; a known one missing goes at the end.
 */
fun orderedTypes(order: List<String>?): List<WorkType> {
    val mine = order.orEmpty().mapNotNull { value ->
        WorkType.entries.find { it.apiValue == value }
    }
        .distinct()
    return mine + WorkType.entries.filter { it !in mine }
}

/**
 * Issue #146: the kinds of works of my vulubu, in my order (issue #166): every type until I
 * choose. Every list of types (my entries, add, feed, pages, rankings, stats) shows these only,
 * and the first one is the type chosen by default.
 */
fun myTypes(stored: List<String>?, order: List<String>? = null): List<WorkType> {
    val all = orderedTypes(order)
    return stored?.let { values -> all.filter { it.apiValue in values } }?.ifEmpty { null } ?: all
}

val LocalMyTypes = compositionLocalOf { WorkType.entries.toList() }
