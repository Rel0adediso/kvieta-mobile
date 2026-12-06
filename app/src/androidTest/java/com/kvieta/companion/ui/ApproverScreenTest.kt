package com.kvieta.companion.ui

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.kvieta.companion.R
import com.kvieta.companion.connection.*
import java.security.KeyPairGenerator
import java.time.Instant
import java.util.Base64
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ApproverScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun opensSettingsAndSendsApprovalOnlyAfterGuardianPin() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val now = Instant.now()
        val request = TimeRequest("11111111-1111-1111-1111-111111111111", 15, "", now.toString(),
            now.plusSeconds(300).toString(), "Pending", null, null)
        val summary = DesktopSnapshot("PC", "Family", now.toString().take(10), now.toString(), false, 0, null,
            emptyList(), timeApprover = true, roleEnrolled = true, guardianSessionAuthorized = true, timeRequest = request)
        val parent = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val encoder = Base64.getEncoder()
        val relay = RelaySettings(RelaySettings.ORIGIN, "a".repeat(64), "b".repeat(64),
            encoder.encodeToString(ByteArray(32)), "c".repeat(64), encoder.encodeToString(parent.public.encoded))
        val identity = object : CompanionIdentity by DeviceIdentity(app, "approver-ui-test") {
            override fun connection(): DesktopConnection? = null
            override fun cached() = summary
            override fun cache(value: DesktopSnapshot?) {}
            override fun remote() = relay
            override fun pendingDecision(): PendingDecision? = null
            override fun saveDecision(value: PendingDecision?) {}
        }
        val sent = AtomicReference<PendingDecision?>()
        val model = ConnectionModel(app, identity, readRelay = { _, _, _ -> summary },
            sendRelay = { _, decision -> sent.set(decision) })
        compose.setContent { KvietaTheme { CompanionApp(model) } }
        compose.waitUntil(10000) { model.ready }
        compose.runOnIdle { model.refresh() }
        compose.waitUntil(10000) { model.canSubmitTimeDecision }
        compose.onNodeWithText(app.getString(R.string.connection_settings)).performScrollTo().performClick()
        compose.onNodeWithText(app.getString(R.string.link_forget)).assertExists()
        compose.onNodeWithText(app.getString(R.string.understood)).performClick()
        val approve = compose.onNodeWithText(app.getString(R.string.approve_minutes, 15))
        approve.performScrollTo().performClick()
        compose.onNodeWithText(app.getString(R.string.pin_dialog_title)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.pin_cancel)).performClick()
        assertNull(sent.get())
        approve.performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performTextInput("1234")
        compose.onNodeWithText(app.getString(R.string.pin_confirm_action)).performClick()
        compose.waitUntil(10000) { sent.get() != null }
        assertEquals(request.id, sent.get()?.requestId)
        assertEquals(true, sent.get()?.approve)
    }
}
