package org.quiedeville.vulubu

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.quiedeville.vulubu.ui.navigation.VulubuNavHost
import org.quiedeville.vulubu.ui.theme.VulubuTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VulubuTheme {
                VulubuNavHost(versionName = BuildConfig.VERSION_FULL)
            }
        }
    }
}
