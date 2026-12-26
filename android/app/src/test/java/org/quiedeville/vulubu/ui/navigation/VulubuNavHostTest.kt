package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class VulubuNavHostTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun startsOnTheHomeScreen() {
        lateinit var navController: TestNavHostController
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(versionName = "0.1.0+1", navController = navController)
        }

        assertEquals(Routes.HOME, navController.currentDestination?.route)
        composeRule.onNodeWithText("Version 0.1.0+1").assertIsDisplayed()
    }
}
