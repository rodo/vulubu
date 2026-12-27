package org.quiedeville.vulubu.ui.auth

import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Issue #20: the spinner of a busy submit button is a 20 dp circle, not a squashed 40 dp one. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SubmitButtonTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun busyLoginShowsASquareSpinnerInADisabledButton() {
        composeRule.setContent {
            LoginScreen(
                state = AuthState(busy = true),
                versionName = "0.0.0+0",
                onLogin = { _, _ -> },
                onResend = {},
                onRegister = {},
                onForgot = {}
            )
        }
        composeRule.onNodeWithTag("submit").assertIsNotEnabled()
        composeRule.onNodeWithTag("submit-progress", useUnmergedTree = true)
            .assertWidthIsEqualTo(20.dp)
            .assertHeightIsEqualTo(20.dp)
    }
}
