package org.quiedeville.vulubu.ui.show

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.model.ShowRole

/** Time between the last keystroke and the request (the server allows 60 a minute). */
private const val DEBOUNCE_MS = 300L

/**
 * A text field that proposes values from the server as one types (2 characters at least),
 * listed under it; offline the list stays empty and the field is a free input.
 */
@Composable
fun <T> SuggestField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    tag: String,
    fetch: suspend (String) -> List<T>,
    itemText: (T) -> String,
    onPick: (T) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    onDone: (() -> Unit)? = null,
    footer: @Composable () -> Unit = {}
) {
    var suggestions by remember { mutableStateOf(emptyList<T>()) }
    LaunchedEffect(value) {
        suggestions = emptyList()
        if (value.trim().length >= 2) {
            delay(DEBOUNCE_MS)
            // The value already typed is not proposed again.
            suggestions =
                fetch(value).filterNot { itemText(it).equals(value.trim(), ignoreCase = true) }
        }
    }
    Column(modifier.fillMaxWidth()) {
        OutlinedTextField(
            value,
            onValueChange,
            label = { Text(label) },
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                imeAction = if (onDone !=
                    null
                ) {
                    ImeAction.Done
                } else {
                    ImeAction.Default
                }
            ),
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
            modifier = Modifier.fillMaxWidth().testTag(tag)
        )
        suggestions.forEach { item ->
            Text(
                itemText(item),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth().clickable {
                    suggestions = emptyList()
                    onPick(item)
                }.padding(horizontal = 16.dp, vertical = 10.dp).testTag("$tag-suggestion")
            )
        }
        footer()
    }
}

/** OEU-16: the names of one role, each removable, the next one typed with suggestions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NameListField(
    label: String,
    role: ShowRole,
    names: List<String>,
    onChange: (List<String>) -> Unit,
    fetch: suspend (String, String) -> List<String>
) {
    var text by rememberSaveable(role) { mutableStateOf("") }
    fun add(name: String) {
        val clean = name.trim().take(ShowRole.MAX_NAME)
        if (clean.isNotEmpty() &&
            names.none { it.equals(clean, ignoreCase = true) } &&
            names.size < ShowRole.MAX_NAMES
        ) {
            onChange(names + clean)
        }
        text = ""
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (names.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                names.forEach { name ->
                    InputChip(
                        selected = false,
                        onClick = { onChange(names - name) },
                        label = { Text(name) },
                        trailingIcon = {
                            Icon(Icons.Filled.Close, stringResource(R.string.name_remove, name))
                        }
                    )
                }
            }
        }
        if (names.size < ShowRole.MAX_NAMES) {
            SuggestField(
                value = text,
                onValueChange = { text = it.take(ShowRole.MAX_NAME) },
                label = label,
                tag = "names-${role.field}",
                fetch = { fetch(role.suggestRole, it) },
                itemText = { it },
                onPick = ::add,
                onDone = { add(text) },
                footer = {
                    if (text.isNotBlank()) {
                        TextButton(onClick = {
                            add(text)
                        }, modifier = Modifier.testTag("names-${role.field}-add")) {
                            Text(stringResource(R.string.name_add, text.trim()))
                        }
                    }
                }
            )
        }
    }
}
