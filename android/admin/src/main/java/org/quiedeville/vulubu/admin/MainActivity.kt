package org.quiedeville.vulubu.admin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val session = (application as AdminApp).session()
        setContent {
            MaterialTheme(
                colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            ) {
                AdminRoot(session, BuildConfig.VERSION_FULL)
            }
        }
    }
}

/** Login (staff only), then the dashboard (ADM-1 to 6). */
@Composable
fun AdminRoot(session: AdminSession, versionName: String) {
    val vm = viewModel { AdminViewModel(session) }
    val state by vm.state.collectAsState()
    val loggedIn by vm.isLoggedIn.collectAsState()
    LaunchedEffect(loggedIn) {
        if (loggedIn && state.stats == null && !state.busy) vm.refresh()
    }
    if (loggedIn) {
        DashboardScreen(
            state,
            onPeriod = vm::setPeriod,
            onRefresh = vm::refresh,
            onLogout = vm::logout,
            onRetryArtwork = vm::retryArtwork
        )
    } else {
        AdminLoginScreen(state, versionName, onLogin = vm::login)
    }
}
