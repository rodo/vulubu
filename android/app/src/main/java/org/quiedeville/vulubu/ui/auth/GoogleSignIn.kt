package org.quiedeville.vulubu.ui.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/** Google sign-in failed on the device (no Google account, Play services missing…). */
class GoogleSignInUnavailable(cause: Throwable? = null) : Exception(cause)

/** CPT-5: a Google ID token for the server; `null` when the user cancels. */
fun interface GoogleSignIn {
    suspend fun idToken(activity: Context): String?
}

/** Credential Manager with the "Sign in with Google" button flow. */
class CredentialManagerSignIn(private val serverClientId: String) : GoogleSignIn {
    override suspend fun idToken(activity: Context): String? {
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(serverClientId).build())
            .build()
        val credential = try {
            CredentialManager.create(activity).getCredential(activity, request).credential
        } catch (e: GetCredentialCancellationException) {
            return null
        } catch (e: NoCredentialException) {
            // No Google account on the device.
            throw GoogleSignInUnavailable(e)
        } catch (e: GetCredentialException) {
            throw GoogleSignInUnavailable(e)
        }
        if (credential !is CustomCredential ||
            credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            throw GoogleSignInUnavailable()
        }
        return GoogleIdTokenCredential.createFrom(credential.data).idToken
    }
}
