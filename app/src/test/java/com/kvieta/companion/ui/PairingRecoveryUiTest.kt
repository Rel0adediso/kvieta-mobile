package com.kvieta.companion.ui

import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.kvieta.companion.connection.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "tr-rTR-w400dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PairingRecoveryUiTest {
    @get:Rule val compose = createComposeRule()
    private class Identity(var peer: DesktopConnection?) : CompanionIdentity {
        var forgotten = 0
        var relay: RelaySettings? = null
        var record: PendingDecision? = null
        var summary: DesktopSnapshot? = null
        override fun connection() = peer
        override fun save(connection: DesktopConnection) { peer = connection }
        override fun forget() { forgotten++; peer = null }
        override fun remote(): RelaySettings? = relay
        override fun saveRemote(value: RelaySettings?) { relay = value }
        override fun remoteSequence() = 0L
        override fun acceptRemoteSequence(value: Long) {}
        override fun cache(value: DesktopSnapshot?) {}
        override fun cached(): DesktopSnapshot? = summary
        override fun pendingDecision(): PendingDecision? = record
        override fun saveDecision(value: PendingDecision?) { record = value }
        override fun ensure() {}
        override val deviceId = "test"
        override val publicKey = ""
        override fun sign(content: String) = error("No network expected in recovery UI test")
    }
    private fun invite() = "kvieta-companion://pair?v=1&origin=https%3A%2F%2F192.168.1.50%3A24882" +
        "&pin=${"AB".repeat(32)}&token=${"CD".repeat(32)}&expires=${System.currentTimeMillis() / 1000 + 120}"

    @Test fun lostCommandResponseKeepsRelaySlotUntilMatchingPcReceipt() {
        val identity = Identity(null).apply {
            relay = RelaySettings(RelaySettings.ORIGIN, "a".repeat(64), "b".repeat(64),
                Base64.getEncoder().encodeToString(ByteArray(32)), "c".repeat(64))
            summary = DesktopSnapshot("PC", "Personal", "2026-12-02", Instant.now().toString(),
                false, 0, 3600, emptyList())
        }
        val sends = mutableListOf<PendingDecision>()
        val model = ConnectionModel(ApplicationProvider.getApplicationContext(), identity,
            readRelay = { _, _, _ -> requireNotNull(identity.summary) },
            sendRelay = { _, command -> sends += command; throw IOException("Response lost") })
        fun await(condition: () -> Boolean) = compose.waitUntil(10000) {
            shadowOf(Looper.getMainLooper()).idle()
            condition()
        }
        compose.setContent { KvietaTheme { CompanionApp(model) } }
        await { model.ready }
        compose.runOnIdle {
            assertFalse(model.canSubmitCommand)
            model.refresh()
        }
        await { model.canSubmitCommand && !model.refreshing }
        compose.runOnIdle { model.submitSessionAction("lock") }
        await { !model.remoteActionExecuting }
        compose.runOnIdle {
            assertEquals(CommandStatus.AWAITING_CONFIRMATION, model.commandStatus)
            assertFalse(model.canSubmitCommand)
            assertEquals(1, sends.size)
            model.submitSessionAction("resume")
            identity.summary = identity.summary?.copy(policyReceipt = PolicyReceipt("another-command", "Applied"))
            model.refresh()
        }
        await { model.snapshot?.policyReceipt?.decisionId == "another-command" && !model.refreshing }
        compose.runOnIdle {
            assertFalse(model.canSubmitCommand)
            assertEquals(CommandStatus.AWAITING_CONFIRMATION, model.commandStatus)
            val command = sends.single()
            identity.summary = identity.summary?.copy(policyReceipt = PolicyReceipt(command.id, "Applied", command.sequence))
            model.refresh()
        }
        await { model.commandStatus == CommandStatus.APPLIED && model.canSubmitCommand }
        compose.runOnIdle { assertNull(identity.pendingDecision()) }
    }

    @Test fun savedOfflineConnectionStillOffersQrAndCancelPreservesIt() {
        val peer = DesktopConnection("https://192.168.1.50:24882", "AB".repeat(32))
        val identity = Identity(peer)
        val model = ConnectionModel(ApplicationProvider.getApplicationContext(), identity)
        var scans = 0
        lateinit var view: android.view.View
        compose.setContent { KvietaTheme(dark = true) {
            view = LocalView.current
            CompanionApp(model, onScanQr = { scans++ })
        } }
        compose.waitUntil(5000) { model.ready }
        compose.onNodeWithText("QR ile yeniden bağlan").assertIsDisplayed().performClick()
        assertEquals(1, scans)
        assertEquals(0, identity.forgotten)
        assertEquals(peer, identity.peer)
        compose.runOnIdle {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            val file = File("build/reports/ui/qr-recovery-dark.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            model.connectInvite(invite())
        }
        compose.waitUntil(5000) { model.replacementInvite != null }
        compose.onNodeWithText("Bu davetle bağlanılsın mı?").assertExists()
        compose.onNodeWithText("Vazgeç").performClick()
        compose.runOnIdle {
            assertNull(model.replacementInvite)
            assertTrue(model.saved)
            assertEquals(peer, identity.peer)
            assertEquals(0, identity.forgotten)
        }
    }

    @Test fun firstScreenLaunchesQrDirectly() {
        var scans = 0
        compose.setContent { KvietaTheme { CompanionApp(onScanQr = { scans++ }) } }
        compose.onNodeWithText("Bilgisayar QR kodunu okut").performScrollTo().performClick()
        assertEquals(1, scans)
        // Production ViewModelProvider still has its required single-Application constructor.
        assertNotNull(ConnectionModel::class.java.getConstructor(Application::class.java))
    }

    @Test fun firstInvitationWaitsForConfirmationAndCancelLeavesPhoneUnpaired() {
        val identity = Identity(null)
        val model = ConnectionModel(ApplicationProvider.getApplicationContext(), identity)
        compose.setContent { KvietaTheme { CompanionApp(model, onScanQr = {}) } }
        compose.waitUntil(5000) { model.ready }
        compose.runOnIdle { model.connectInvite(invite()) }
        compose.waitUntil(5000) { model.replacementInvite != null }
        compose.onNodeWithText("Bu davetle bağlanılsın mı?").assertExists()
        compose.onNodeWithText("Vazgeç").performClick()
        compose.runOnIdle {
            assertNull(model.replacementInvite)
            assertFalse(model.saved)
            assertNull(identity.peer)
            assertNull(identity.relay)
        }
    }

    @Test fun invalidInviteDoesNotReplaceSavedConnection() {
        val peer = DesktopConnection("https://192.168.1.50:24882", "AB".repeat(32))
        val identity = Identity(peer)
        val model = ConnectionModel(ApplicationProvider.getApplicationContext(), identity)
        compose.setContent { KvietaTheme { CompanionApp(model, onScanQr = {}) } }
        compose.waitUntil(5000) { model.ready }
        compose.runOnIdle { model.connectInvite("https://unrelated.example/") }
        compose.waitForIdle()
        compose.runOnIdle {
            assertNull(model.replacementInvite)
            assertEquals(peer, identity.peer)
            assertEquals(0, identity.forgotten)
        }
    }

}
