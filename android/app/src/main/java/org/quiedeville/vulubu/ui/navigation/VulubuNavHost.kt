package org.quiedeville.vulubu.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import org.quiedeville.vulubu.ui.home.HomeScreen

@Composable
fun VulubuNavHost(versionName: String, navController: NavHostController = rememberNavController()) {
    NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) { HomeScreen(versionName = versionName) }
    }
}
