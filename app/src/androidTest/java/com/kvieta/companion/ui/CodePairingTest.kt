package com.kvieta.companion.ui

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.kvieta.companion.R
import com.kvieta.companion.connection.ConnectionModel
import com.kvieta.companion.connection.DeviceIdentity
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class CodePairingTest {
    @get:Rule val compose = createComposeRule()

    @Test fun scannerFallbackRequiresExactlySixDigits() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val model = ConnectionModel(app, DeviceIdentity(app, "code-ui-test"))
        compose.setContent { KvietaTheme { CompanionApp(model) } }
        compose.waitUntil(10000) { model.ready }
        compose.runOnIdle { model.requestManualPairing() }
        val field = compose.onNode(hasSetTextAction())
        val connect = compose.onNodeWithText(app.getString(R.string.link_connect))
        field.performTextInput("01234")
        connect.assertIsNotEnabled()
        field.performTextInput("5")
        connect.assertIsEnabled()
        compose.onNodeWithText(app.getString(R.string.link_cancel)).performClick()
        compose.runOnIdle { assertFalse(model.saved) }
    }
}
