package org.quiedeville.vulubu.ui.add

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Year
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.model.BookKind
import org.quiedeville.vulubu.core.model.Isbn
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.repo.ManualWork
import org.quiedeville.vulubu.ui.common.BookKindPicker
import org.quiedeville.vulubu.ui.common.label

/** OEU-4: a work not found anywhere, typed with the fields of its type. */
/** The server's limit for a book's publisher and collection (docs/data-model.md § 5.2). */
const val BOOK_TEXT_MAX = 200

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualWorkScreen(
    type: WorkType,
    busy: Boolean,
    onSave: (ManualWork) -> Unit,
    onBack: () -> Unit
) {
    var title by rememberSaveable { mutableStateOf("") }
    var original by rememberSaveable { mutableStateOf("") }
    var year by rememberSaveable { mutableStateOf("") }
    var people by rememberSaveable { mutableStateOf("") }
    var isbn by rememberSaveable { mutableStateOf("") }
    var publisher by rememberSaveable { mutableStateOf("") }
    var collection by rememberSaveable { mutableStateOf("") }
    var bookKind by rememberSaveable { mutableStateOf<BookKind?>(null) }
    var number by rememberSaveable { mutableStateOf("") }

    val yearValue = year.toIntOrNull()
    val yearOk = year.isBlank() || (yearValue != null && yearValue in 1000..Year.now().value + 5)
    val isbn13 = isbn.takeIf { it.isNotBlank() }?.let(Isbn::toIsbn13)
    val isbnOk = isbn.isBlank() || isbn13 != null
    val numberValue = number.toIntOrNull()
    val numberOk = number.isBlank() || (numberValue != null && numberValue > 0)
    val valid = title.isNotBlank() && title.length <= 300 && yearOk && isbnOk && numberOk

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.manual_title, stringResource(type.label())))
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
            Modifier.padding(
                padding
            ).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(title, { title = it }, label = {
                Text(
                    stringResource(R.string.field_title) + " *"
                )
            }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("manual-title"))
            OutlinedTextField(original, {
                original = it
            }, label = {
                Text(stringResource(R.string.field_original_title))
            }, singleLine = true, modifier = Modifier.fillMaxWidth())
            val peopleLabel = when (type) {
                WorkType.BOOK -> R.string.field_authors
                WorkType.FILM -> R.string.field_directors
                // A show has its own form (issue #79): never typed here.
                WorkType.SERIES, WorkType.VIDEO, WorkType.SHOW -> R.string.field_creators
            }
            OutlinedTextField(
                people,
                { people = it },
                label = { Text(stringResource(peopleLabel)) },
                supportingText = { Text(stringResource(R.string.field_comma_separated)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                year,
                { year = it.filter(Char::isDigit).take(4) },
                label = {
                    Text(
                        stringResource(
                            if (type ==
                                WorkType.SERIES
                            ) {
                                R.string.field_first_year
                            } else {
                                R.string.field_year
                            }
                        )
                    )
                },
                isError = !yearOk,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            if (type == WorkType.BOOK) {
                OutlinedTextField(
                    isbn,
                    { isbn = it },
                    label = { Text(stringResource(R.string.field_isbn)) },
                    isError = !isbnOk,
                    supportingText = if (!isbnOk) {
                        (
                            {
                                Text(stringResource(R.string.isbn_invalid))
                            }
                            )
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                // Issue #39
                OutlinedTextField(
                    publisher,
                    { publisher = it.take(BOOK_TEXT_MAX) },
                    label = { Text(stringResource(R.string.field_publisher)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("manual-publisher")
                )
                OutlinedTextField(
                    collection,
                    { collection = it.take(BOOK_TEXT_MAX) },
                    label = { Text(stringResource(R.string.field_collection)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("manual-collection")
                )
                // Issue #24
                Text(
                    stringResource(R.string.field_book_kind),
                    style = MaterialTheme.typography.titleSmall
                )
                BookKindPicker(bookKind, { bookKind = it })
            }
            val numberLabel = when (type) {
                WorkType.BOOK -> R.string.field_page_count
                WorkType.FILM -> R.string.field_runtime
                WorkType.SERIES, WorkType.VIDEO, WorkType.SHOW -> R.string.field_season_count
            }
            OutlinedTextField(
                number,
                { number = it.filter(Char::isDigit).take(5) },
                label = { Text(stringResource(numberLabel)) },
                isError = !numberOk,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    onSave(
                        ManualWork(
                            type = type,
                            title = title,
                            originalTitle = original,
                            year = yearValue,
                            people = people.split(',').map(String::trim).filter(String::isNotEmpty),
                            isbn13 = isbn13,
                            publisher = publisher.takeIf { type == WorkType.BOOK },
                            collection = collection.takeIf { type == WorkType.BOOK },
                            bookKind = bookKind.takeIf { type == WorkType.BOOK },
                            pageCount = numberValue.takeIf { type == WorkType.BOOK },
                            runtimeMinutes = numberValue.takeIf { type == WorkType.FILM },
                            seasonCount = numberValue.takeIf { type == WorkType.SERIES }
                        )
                    )
                },
                enabled = valid && !busy,
                modifier = Modifier.fillMaxWidth().testTag("manual-save")
            ) { Text(stringResource(R.string.action_next)) }
        }
    }
}
