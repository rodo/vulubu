package org.quiedeville.vulubu.ui.book

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.BookKind
import org.quiedeville.vulubu.core.model.WorkDetails
import org.quiedeville.vulubu.data.repo.CatalogRepository
import org.quiedeville.vulubu.ui.add.BOOK_TEXT_MAX
import org.quiedeville.vulubu.ui.auth.ErrorText
import org.quiedeville.vulubu.ui.common.BookKindPicker
import org.quiedeville.vulubu.ui.common.UiError
import org.quiedeville.vulubu.ui.common.bookDetails
import org.quiedeville.vulubu.ui.common.label

data class BookDetailsState(
    val work: WorkDto? = null,
    val busy: Boolean = false,
    val saved: Boolean = false,
    val error: UiError? = null
) {
    val book: WorkDetails.Book? get() = work?.bookDetails()
}

/** Issue #39: complete a book's missing publisher or collection (network only). */
class BookDetailsViewModel(private val catalog: CatalogRepository, private val workId: String) :
    ViewModel() {
    private val _state = MutableStateFlow(BookDetailsState())
    val state: StateFlow<BookDetailsState> = _state

    init {
        load()
    }

    fun load() = launch { _state.update { it.copy(work = catalog.work(workId), busy = false) } }

    fun save(publisher: String, collection: String, kind: BookKind? = null) = launch {
        val work = catalog.fillBookDetails(workId, publisher, collection, kind)
        _state.update { it.copy(work = work, busy = false, saved = true) }
    }

    private fun launch(action: suspend () -> Unit) {
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = UiError.from(e)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookDetailsScreen(
    state: BookDetailsState,
    onSave: (publisher: String, collection: String, kind: BookKind?) -> Unit,
    onReport: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit
) {
    var publisher by rememberSaveable { mutableStateOf("") }
    var collection by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf<BookKind?>(null) }
    val book = state.book
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.book_details_title)) },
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
            Modifier.padding(
                padding
            ).fillMaxSize().imePadding().verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ErrorText(state.error)
            if (book == null) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    if (state.busy) {
                        CircularProgressIndicator()
                    } else {
                        TextButton(onClick = onRetry) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
                return@Column
            }
            Text(state.work?.title.orEmpty(), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.book_details_rule),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // A filled field is shown, not editable: replacing it is for the moderators.
            BookField(book.publisher, publisher, {
                publisher = it
            }, R.string.field_publisher, "fill-publisher")
            BookField(book.collection, collection, {
                collection = it
            }, R.string.field_collection, "fill-collection")
            // Issue #24: the form, under the same rule.
            val current = BookKind.fromApiValue(book.kind)
            if (current != null) {
                BookField(
                    stringResource(current.label()),
                    "",
                    {},
                    R.string.field_book_kind,
                    "fill-kind"
                )
            } else {
                Text(
                    stringResource(R.string.field_book_kind),
                    style = MaterialTheme.typography.titleSmall
                )
                BookKindPicker(kind, { kind = it })
            }
            Button(
                onClick = { onSave(publisher, collection, kind.takeIf { current == null }) },
                enabled = !state.busy &&
                    (
                        (book.publisher.isNullOrBlank() && publisher.isNotBlank()) ||
                            (book.collection.isNullOrBlank() && collection.isNotBlank()) ||
                            (current == null && kind != null)
                        ),
                modifier = Modifier.fillMaxWidth().testTag("fill-save")
            ) { Text(stringResource(R.string.action_save)) }
            TextButton(onClick = onReport, modifier = Modifier.testTag("report-work-info")) {
                Text(stringResource(R.string.action_report_wrong_info))
            }
        }
    }
}

@Composable
private fun BookField(
    current: String?,
    value: String,
    onValue: (String) -> Unit,
    label: Int,
    tag: String
) {
    if (!current.isNullOrBlank()) {
        OutlinedTextField(
            current,
            {},
            readOnly = true,
            enabled = false,
            label = { Text(stringResource(label)) },
            modifier = Modifier.fillMaxWidth().testTag("$tag-filled")
        )
    } else {
        OutlinedTextField(
            value,
            { onValue(it.take(BOOK_TEXT_MAX)) },
            label = { Text(stringResource(label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag(tag)
        )
    }
}
