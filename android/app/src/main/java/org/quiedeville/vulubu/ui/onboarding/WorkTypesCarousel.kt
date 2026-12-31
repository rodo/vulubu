package org.quiedeville.vulubu.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.model.WorkType

/** One card of the carousel: a kind of work, or the broccoli in the middle. */
private sealed interface Card {
    data class Type(val type: WorkType) : Card
    data object Broccoli : Card
}

/** The broccoli card sits in the middle: after 3 of 5 types, after 2 of 4. */
private fun cards(types: List<WorkType>): List<Card> {
    val cards = types.map<WorkType, Card> { Card.Type(it) }.toMutableList()
    cards.add((types.size + 1) / 2, Card.Broccoli)
    return cards
}

private fun WorkType.glyph(): String = when (this) {
    WorkType.BOOK -> "📚"
    WorkType.FILM -> "🎬"
    WorkType.SERIES -> "📺"
    WorkType.VIDEO -> "▶️"
    WorkType.SHOW -> "🎭"
}

private fun WorkType.question(): Int = when (this) {
    WorkType.BOOK -> R.string.onboarding_types_book
    WorkType.FILM -> R.string.onboarding_types_film
    WorkType.SERIES -> R.string.onboarding_types_series
    WorkType.VIDEO -> R.string.onboarding_types_video
    WorkType.SHOW -> R.string.onboarding_types_show
}

/**
 * Issue #146, screen 17: at first launch, until I choose, one card per kind of work ("Do you want
 * to see books in your vulubu?") answered Yes or No, with a broccoli in the middle that changes
 * nothing. At the end the "Yes" are my kinds of works; all "No" starts again. "Skip" keeps them
 * all. [onDone] receives the kinds chosen.
 */
@Composable
fun WorkTypesCarousel(onDone: (List<WorkType>) -> Unit, types: List<WorkType> = WorkType.entries) {
    val cards = cards(types)
    var index by rememberSaveable { mutableIntStateOf(0) }
    var chosen by rememberSaveable { mutableStateOf(listOf<String>()) }
    // The broccoli's reply, shown on its card before moving on: null until answered.
    var wink by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var restarted by rememberSaveable { mutableStateOf(false) }
    // The carousel is answered or skipped, never left with Back.
    BackHandler {}

    fun next(yes: Boolean) {
        val card = cards[index]
        if (card is Card.Type && yes) chosen = chosen + card.type.apiValue
        if (index < cards.lastIndex) {
            index++
            return
        }
        val kinds = types.filter { it.apiValue in chosen }
        if (kinds.isEmpty()) {
            // At least one kind of work: start again, saying why.
            restarted = true
            chosen = emptyList()
            wink = null
            index = 0
        } else {
            onDone(kinds)
        }
    }

    Surface(Modifier.fillMaxSize().testTag("work-types-carousel")) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.onboarding_types_step, index + 1, cards.size),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { onDone(types) },
                    modifier = Modifier.testTag("carousel-skip")
                ) { Text(stringResource(R.string.onboarding_types_skip)) }
            }
            if (restarted) {
                Text(
                    stringResource(R.string.onboarding_types_none),
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp).testTag("carousel-none")
                )
            }
            AnimatedContent(index, Modifier.weight(1f), label = "card") { shown ->
                val card = cards[shown]
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // A single character: decorative, the question says it all.
                        Text(
                            if (card is Card.Type) card.type.glyph() else "🥦",
                            style = MaterialTheme.typography.displayMedium,
                            modifier = Modifier.clearAndSetSemantics {}
                        )
                        Text(
                            stringResource(
                                when {
                                    card is Card.Type -> card.type.question()
                                    wink == true -> R.string.onboarding_broccoli_yes
                                    wink == false -> R.string.onboarding_broccoli_no
                                    else -> R.string.onboarding_broccoli
                                }
                            ),
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.semantics { heading() }.testTag("carousel-question")
                        )
                    }
                }
            }
            val card = cards[index]
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)
            ) {
                if (card is Card.Broccoli && wink != null) {
                    Button(
                        onClick = { next(false) },
                        modifier = Modifier.testTag("carousel-next")
                    ) { Text(stringResource(R.string.onboarding_types_next)) }
                } else {
                    OutlinedButton(
                        onClick = { if (card is Card.Broccoli) wink = false else next(false) },
                        modifier = Modifier.weight(1f).testTag("carousel-no")
                    ) { Text(stringResource(R.string.onboarding_types_no)) }
                    Button(
                        onClick = { if (card is Card.Broccoli) wink = true else next(true) },
                        modifier = Modifier.weight(1f).testTag("carousel-yes")
                    ) { Text(stringResource(R.string.onboarding_types_yes)) }
                }
            }
        }
    }
}
