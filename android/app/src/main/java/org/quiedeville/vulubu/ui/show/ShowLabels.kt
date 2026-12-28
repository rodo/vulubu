package org.quiedeville.vulubu.ui.show

import androidx.annotation.StringRes
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.model.ShowKind
import org.quiedeville.vulubu.core.model.ShowRole

@StringRes
fun ShowKind.label(): Int = when (this) {
    ShowKind.THEATRE -> R.string.kind_theatre
    ShowKind.CONCERT -> R.string.kind_concert
    ShowKind.DANCE -> R.string.kind_dance
    ShowKind.OPERA -> R.string.kind_opera
    ShowKind.MUSICAL -> R.string.kind_musical
    ShowKind.COMEDY -> R.string.kind_comedy
    ShowKind.CIRCUS -> R.string.kind_circus
    ShowKind.PUPPETRY -> R.string.kind_puppetry
    ShowKind.OTHER -> R.string.kind_other
}

@StringRes
fun ShowRole.label(): Int = when (this) {
    ShowRole.PLAYWRIGHTS -> R.string.role_playwrights
    ShowRole.DIRECTORS -> R.string.role_directors
    ShowRole.CAST -> R.string.role_cast
    ShowRole.PERFORMERS -> R.string.role_performers
    ShowRole.OPENING_ACTS -> R.string.role_opening_acts
}

/** "Directed by: %1$s" and the like, before the names of a role (screen 6). */
@StringRes
fun ShowRole.creditLabel(): Int = when (this) {
    ShowRole.PLAYWRIGHTS -> R.string.credit_playwrights
    ShowRole.DIRECTORS -> R.string.credit_directors
    ShowRole.CAST -> R.string.credit_cast
    ShowRole.PERFORMERS -> R.string.credit_performers
    ShowRole.OPENING_ACTS -> R.string.credit_opening_acts
}
