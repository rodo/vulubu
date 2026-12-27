package org.quiedeville.vulubu.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.ui.common.UiError

@Composable
private fun AuthFrame(title: String, content: @Composable () -> Unit) {
    Scaffold { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall)
            Text(stringResource(R.string.home_tagline), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
fun ErrorText(error: UiError?) {
    val text = when (error) {
        null -> return
        UiError.Network -> stringResource(R.string.error_network)
        UiError.Unknown -> stringResource(R.string.error_unknown)
        is UiError.Server -> error.message.ifBlank { stringResource(R.string.error_unknown) }
    }
    Text(text, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error"))
}

// Autofill content types: the password manager fills these fields and offers
// to save what was typed (a new account: New* types, it may suggest a password).
@Composable
private fun EmailField(value: String, newAccount: Boolean = false, onChange: (String) -> Unit) {
    val type = if (newAccount) ContentType.NewUsername else ContentType.Username
    OutlinedTextField(
        value,
        onChange,
        label = { Text(stringResource(R.string.field_email)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        modifier = Modifier.fillMaxWidth().testTag("email").semantics { contentType = type }
    )
}

@Composable
private fun PasswordField(value: String, newAccount: Boolean = false, onChange: (String) -> Unit) {
    val type = if (newAccount) ContentType.NewPassword else ContentType.Password
    OutlinedTextField(
        value,
        onChange,
        label = { Text(stringResource(R.string.field_password)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth().testTag("password").semantics { contentType = type }
    )
}

@Composable
private fun SubmitButton(label: String, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled && !busy,
        modifier = Modifier.fillMaxWidth().testTag("submit")
    ) {
        if (busy) {
            // Material's default is 40 dp with a 4 dp stroke: sized to the label line instead.
            CircularProgressIndicator(
                Modifier.size(20.dp).testTag("submit-progress"),
                color = LocalContentColor.current,
                strokeWidth = 2.dp
            )
        } else {
            Text(label)
        }
    }
}

@Composable
fun LoginScreen(
    state: AuthState,
    versionName: String,
    onLogin: (String, String) -> Unit,
    onResend: (String) -> Unit,
    onRegister: () -> Unit,
    onForgot: () -> Unit,
    onGoogle: (() -> Unit)? = null,
    onGoogleCreate: (String, String) -> Unit = { _, _ -> },
    onGoogleCancel: () -> Unit = {}
) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    if (state.googleToken != null) {
        GooglePseudo(state, onGoogleCreate, onGoogleCancel)
        return
    }
    AuthFrame(stringResource(R.string.login_title)) {
        if (onGoogle != null) {
            OutlinedButton(
                onClick = onGoogle,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().testTag("google-sign-in")
            ) { Text(stringResource(R.string.login_google)) }
            if (state.googleUnavailable) {
                Text(
                    stringResource(R.string.login_google_unavailable),
                    color = MaterialTheme.colorScheme.error
                )
            }
            Text(
                stringResource(R.string.login_or),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
        }
        EmailField(email) { email = it }
        PasswordField(password) { password = it }
        ErrorText(state.error)
        if (state.needsVerification) {
            OutlinedButton(onClick = {
                onResend(email)
            }, enabled = !state.busy) { Text(stringResource(R.string.login_resend)) }
        }
        if (state.mailSent) Text(stringResource(R.string.mail_sent_verification))
        SubmitButton(
            stringResource(R.string.login_submit),
            state.busy,
            email.isNotBlank() && password.isNotEmpty()
        ) {
            onLogin(email, password)
        }
        TextButton(onClick = onRegister) { Text(stringResource(R.string.login_create_account)) }
        TextButton(onClick = onForgot) { Text(stringResource(R.string.login_forgot)) }
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.home_version, versionName),
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
fun RegisterScreen(
    state: AuthState,
    onRegister: (String, String, String, String) -> Unit,
    onBack: () -> Unit
) {
    var email by rememberSaveable { mutableStateOf("") }
    var pseudo by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    val language = if (LocalLocale.current.platformLocale.language == "fr") "fr" else "en"
    val autofill = LocalAutofillManager.current
    // The account exists: offer to save the e-mail and password (a successful
    // login needs nothing, leaving the screen commits the autofill session).
    LaunchedEffect(state.mailSent) { if (state.mailSent) autofill?.commit() }
    AuthFrame(stringResource(R.string.register_title)) {
        if (state.mailSent) {
            Text(stringResource(R.string.register_done))
            Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.register_to_login))
            }
            return@AuthFrame
        }
        EmailField(email, newAccount = true) { email = it }
        OutlinedTextField(
            pseudo,
            { pseudo = it },
            label = { Text(stringResource(R.string.field_pseudo)) },
            supportingText = { Text(stringResource(R.string.field_pseudo_help)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("pseudo")
        )
        PasswordField(password, newAccount = true) { password = it }
        ErrorText(state.error)
        SubmitButton(
            stringResource(R.string.register_submit),
            state.busy,
            email.isNotBlank() && pseudo.isNotBlank() && password.isNotEmpty()
        ) { onRegister(email, password, pseudo, language) }
        TextButton(onClick = onBack) { Text(stringResource(R.string.register_to_login)) }
    }
}

@Composable
fun ForgotPasswordScreen(state: AuthState, onSend: (String) -> Unit, onBack: () -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    AuthFrame(stringResource(R.string.forgot_title)) {
        Text(stringResource(R.string.forgot_help))
        EmailField(email) { email = it }
        ErrorText(state.error)
        if (state.mailSent) {
            Text(
                stringResource(R.string.mail_sent_reset),
                modifier = Modifier.testTag("mail-sent")
            )
        }
        SubmitButton(stringResource(R.string.forgot_submit), state.busy, email.isNotBlank()) {
            onSend(email)
        }
        TextButton(onClick = onBack) { Text(stringResource(R.string.register_to_login)) }
    }
}

/** CPT-5: a first Google sign-in creates the account, which needs a pseudo. */
@Composable
private fun GooglePseudo(
    state: AuthState,
    onCreate: (String, String) -> Unit,
    onCancel: () -> Unit
) {
    var pseudo by rememberSaveable { mutableStateOf("") }
    val language = if (LocalLocale.current.platformLocale.language == "fr") "fr" else "en"
    AuthFrame(stringResource(R.string.google_pseudo_title)) {
        Text(stringResource(R.string.google_pseudo_text))
        OutlinedTextField(
            pseudo,
            { pseudo = it },
            label = { Text(stringResource(R.string.field_pseudo)) },
            supportingText = { Text(stringResource(R.string.field_pseudo_help)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("google-pseudo")
        )
        ErrorText(state.error)
        SubmitButton(
            stringResource(R.string.google_pseudo_submit),
            state.busy,
            pseudo.isNotBlank()
        ) {
            onCreate(pseudo, language)
        }
        TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
    }
}
