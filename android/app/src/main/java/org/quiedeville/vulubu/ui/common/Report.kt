package org.quiedeville.vulubu.ui.common

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.ReportRequest
import org.quiedeville.vulubu.data.repo.SocialRepository
import org.quiedeville.vulubu.ui.auth.ErrorText

/** SOC-8 reasons, as the server knows them. */
enum class ReportReason(val apiValue: String, val label: Int) {
    SPAM("spam", R.string.report_reason_spam),
    ABUSE("abuse", R.string.report_reason_abuse),
    SPOILER("spoiler", R.string.report_reason_spoiler),
    OTHER("other", R.string.report_reason_other),

    /** Issue #39: a work's publisher or collection. */
    WRONG_INFO("wrong_info", R.string.report_reason_wrong_info)
}

/** The reasons offered for a target: wrong information is only about a work. */
fun ReportTarget.reasons(): List<ReportReason> = when (this) {
    is ReportTarget.Work -> listOf(ReportReason.WRONG_INFO, ReportReason.OTHER)
    else -> ReportReason.entries - ReportReason.WRONG_INFO
}

/** What is reported: an account, one of its shared entries, or a recommendation I received. */
sealed interface ReportTarget {
    data class User(val pseudo: String) : ReportTarget
    data class Entry(val id: String) : ReportTarget
    data class Recommendation(val id: Long) : ReportTarget
    data class Work(val id: String) : ReportTarget
}

data class ReportState(
    val target: ReportTarget? = null,
    val busy: Boolean = false,
    val sent: Boolean = false,
    val error: UiError? = null
)

class ReportViewModel(private val social: SocialRepository, target: ReportTarget) : ViewModel() {
    private val _state = MutableStateFlow(ReportState(target = target))
    val state: StateFlow<ReportState> = _state

    fun send(reason: ReportReason, comment: String) {
        val target = _state.value.target ?: return
        _state.update { it.copy(busy = true, error = null) }
        val request = when (target) {
            is ReportTarget.User -> ReportRequest(
                reason.apiValue,
                comment.trim(),
                pseudo = target.pseudo
            )
            is ReportTarget.Entry -> ReportRequest(
                reason.apiValue,
                comment.trim(),
                entryId = target.id
            )
            is ReportTarget.Recommendation -> ReportRequest(
                reason.apiValue,
                comment.trim(),
                recommendationId = target.id
            )
            is ReportTarget.Work -> ReportRequest(
                reason.apiValue,
                comment.trim(),
                workId = target.id
            )
        }
        viewModelScope.launch {
            try {
                social.report(request)
                _state.update { it.copy(busy = false, sent = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = UiError.from(e)) }
            }
        }
    }
}

/** SOC-8: report an account or one of its notes; the moderators read it in the Django admin. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScreen(state: ReportState, onSend: (ReportReason, String) -> Unit, onBack: () -> Unit) {
    val reasons = state.target?.reasons() ?: ReportReason.entries
    var reason by rememberSaveable { mutableStateOf(reasons.first()) }
    var comment by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val thanks = stringResource(R.string.report_sent)
    LaunchedEffect(state.sent) {
        if (state.sent) {
            Toast.makeText(context, thanks, Toast.LENGTH_SHORT).show()
            onBack()
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val title = when (state.target) {
                        is ReportTarget.User -> R.string.action_report_user
                        is ReportTarget.Recommendation -> R.string.report_recommendation_title
                        is ReportTarget.Work -> R.string.action_report_wrong_info
                        else -> R.string.report_entry_title
                    }
                    Text(stringResource(title))
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.action_back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            reasons.forEach { r ->
                Row(
                    Modifier.fillMaxWidth()
                        .selectable(selected = reason == r, role = Role.RadioButton, onClick = {
                            reason =
                                r
                        })
                        .padding(vertical = 4.dp)
                        .testTag("reason-${r.apiValue}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = reason == r, onClick = null)
                    Text(stringResource(r.label), Modifier.padding(start = 8.dp))
                }
            }
            OutlinedTextField(
                comment,
                { comment = it },
                label = { Text(stringResource(R.string.report_comment)) },
                supportingText = { Text("${comment.length} / $MAX_COMMENT") },
                isError = comment.length > MAX_COMMENT,
                minLines = 3,
                modifier = Modifier.fillMaxWidth().testTag("report-comment")
            )
            ErrorText(state.error)
            Button(
                onClick = { onSend(reason, comment) },
                enabled = !state.busy && !state.sent && comment.length <= MAX_COMMENT,
                modifier = Modifier.align(Alignment.End).testTag("report-send")
            ) { Text(stringResource(R.string.action_send)) }
        }
    }
}

const val MAX_COMMENT = 1000
