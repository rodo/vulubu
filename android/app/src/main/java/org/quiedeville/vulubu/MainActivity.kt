package org.quiedeville.vulubu

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.flow.MutableStateFlow
import org.quiedeville.vulubu.ui.navigation.VulubuNavHost
import org.quiedeville.vulubu.ui.theme.VulubuTheme

class MainActivity : ComponentActivity() {
    /** Issue #17: the text shared from another app (a video link), until the app opens it. */
    private val shared = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) shared.value = sharedText(intent)
        val container = (application as VulubuApp).container
        setContent {
            VulubuTheme {
                VulubuNavHost(
                    container = container,
                    versionName = BuildConfig.VERSION_FULL,
                    sharedText = shared,
                    onSharedTextOpened = { shared.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        sharedText(intent)?.let { shared.value = it }
    }

    private fun sharedText(intent: Intent?): String? =
        intent?.takeIf { it.action == Intent.ACTION_SEND && it.type == "text/plain" }
            ?.getStringExtra(Intent.EXTRA_TEXT)
            ?.takeIf { it.isNotBlank() }
}
