package com.mwalczak.garden.ui

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.mwalczak.garden.R
import com.mwalczak.garden.data.Api
import kotlinx.coroutines.launch

/**
 * Asks Google for an ID token meant for the garden's server, whose client ID it uses. Google gives it only to an app
 * registered with this package name and signing key. Null when the user backed out.
 */
private suspend fun googleIdToken(context: Context, api: Api): String? {
    val clientId = api.googleClientId() ?: error("Logowanie przez Google nie jest jeszcze włączone na serwerze.")
    val request = GetCredentialRequest.Builder().addCredentialOption(GetSignInWithGoogleOption.Builder(clientId).build()).build()
    val credential = try {
        CredentialManager.create(context).getCredential(context, request).credential
    } catch (e: GetCredentialCancellationException) {
        // Google also says "cancelled" when it doesn't know the app; then the message has its error number, like [28444].
        if (e.message?.contains('[') == true) error("Google nie potwierdził logowania: ${e.message}")
        return null
    } catch (_: NoCredentialException) {
        error("Na tym telefonie nie ma konta Google. Dodaj je w ustawieniach telefonu i spróbuj ponownie.")
    } catch (e: GetCredentialException) {
        error("Google nie potwierdził logowania: ${e.message ?: e.type}")
    }
    check(credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        "Google nie potwierdził logowania."
    }
    return GoogleIdTokenCredential.createFrom(credential.data).idToken
}

/** So the next sign-in asks which account to use. */
suspend fun forgetGoogle(context: Context) {
    runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
}

@Composable
fun SignInScreen() {
    val ui = LocalUi.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 32.dp),
        Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        UpdateBanner()
        Image(painterResource(R.drawable.logo), null, Modifier.size(80.dp))
        Text("Ogród", style = MaterialTheme.typography.displaySmall)
        Text(
            "Rób zdjęcia roślin i zobacz, jak rosną z latami. Pilnuj, co dziś podlać i przyciąć.",
            color = Muted, textAlign = TextAlign.Center,
        )
        Button(
            {
                scope.launch {
                    busy = true
                    problem = null
                    try {
                        googleIdToken(activity ?: return@launch, ui.app.api)?.let { ui.app.api.signIn(it) }
                    } catch (e: Exception) {
                        problem = e.message ?: "Nie udało się zalogować. Spróbuj ponownie."
                    } finally {
                        busy = false
                    }
                }
            },
            Modifier.fillMaxWidth().padding(top = 8.dp), enabled = !busy,
        ) { Text(if (busy) "Loguję…" else "Zaloguj się przez Google", Modifier.padding(vertical = 6.dp)) }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
    }
}
