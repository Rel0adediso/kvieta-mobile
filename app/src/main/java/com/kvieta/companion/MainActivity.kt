package com.kvieta.companion

import android.os.Bundle
import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kvieta.companion.ui.CompanionApp
import com.kvieta.companion.ui.KvietaTheme
import com.kvieta.companion.connection.ConnectionModel
import com.kvieta.companion.connection.ConnectionProfiles
import com.kvieta.companion.connection.DeviceIdentity
import com.kvieta.companion.connection.RequestPolling
import com.kvieta.companion.focus.FocusModel
import com.kvieta.companion.family.ManagedFamilyDevice
import com.kvieta.companion.family.ManagedFamilyScreen
import com.kvieta.companion.usage.PhoneUsageModel
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.kvieta.companion.widget.KvietaAppWidgetProvider

class MainActivity : KvietaActivity() {
    private lateinit var profiles: ConnectionProfiles
    private var activeId by mutableStateOf(ConnectionProfiles.PRIMARY)
    private var activeConnection by mutableStateOf<ConnectionModel?>(null)
    private val connection get() = requireNotNull(activeConnection)
    private var foreground = false
    private var scanningProfile: String? = null
    private lateinit var usage: PhoneUsageModel
    private lateinit var focus: FocusModel
    private var managed = false
    private val notificationsEnabled = mutableStateOf(false)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        managed = ManagedFamilyDevice.isOwner(this)
        if (managed) {
            setContent { KvietaTheme { ManagedFamilyScreen() } }
            return
        }
        profiles = ConnectionProfiles(this)
        scanningProfile = savedInstanceState?.getString(SCANNING_PROFILE)
        showComputer(profiles.selected())
        focus = ViewModelProvider(this)[FocusModel::class.java]
        usage = ViewModelProvider(this)[PhoneUsageModel::class.java]
        if (savedInstanceState == null) handleIntent(intent)
        syncFcmToken()
        setContent {
            KvietaTheme {
                var picking by rememberSaveable { mutableStateOf(false) }
                var explicitComputer by rememberSaveable { mutableStateOf(false) }
                key(activeId) {
                    CompanionApp(activeConnection, onScanQr = ::launchQrScanner, onEnableNotifications = ::enableNotifications,
                        notificationsEnabled = notificationsEnabled.value, focus = focus, usage = usage,
                        computerProfile = activeId,
                        onChooseComputer = { picking = true },
                        openComputerInitially = explicitComputer)
                }
                if (picking) ComputerPicker(onDismiss = { picking = false }, onSelected = {
                    explicitComputer = true
                    showComputer(it)
                    picking = false
                })
            }
        }
    }

    private fun showComputer(id: String) {
        if (activeConnection != null && activeId == id) return
        activeConnection?.setForeground(false)
        profiles.select(id)
        val factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                requireNotNull(modelClass.cast(ConnectionModel(application, DeviceIdentity(applicationContext, id))))
        }
        val selected = ViewModelProvider(this, factory)["computer-$id", ConnectionModel::class.java]
        activeId = id
        activeConnection = selected
        if (foreground) selected.setForeground(true)
        KvietaAppWidgetProvider.updateAll(this)
    }

    @Composable
    private fun ComputerPicker(onDismiss: () -> Unit, onSelected: (String) -> Unit) {
        val ids = remember { profiles.ids() }
        var names by remember { mutableStateOf(emptyMap<String, String?>()) }
        LaunchedEffect(ids) {
            names = withContext(Dispatchers.IO) {
                ids.associateWith { runCatching { DeviceIdentity(applicationContext, it).cached()?.deviceName }.getOrNull() }
            }
        }
        AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.computers_title)) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 350.dp)) {
                    itemsIndexed(ids, key = { _, id -> id }) { index, id ->
                        val label = names[id] ?: stringResource(R.string.computer_number, index + 1)
                        TextButton(modifier = Modifier.fillMaxWidth(), onClick = { onSelected(id) }) {
                            Text(if (id == activeId) stringResource(R.string.computer_selected, label) else label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { onSelected(profiles.add()) }, enabled = connection.saved) {
                Text(stringResource(R.string.computer_add))
            } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.link_cancel)) } },
        )
    }

    private fun syncFcmToken() {
        runCatching {
            com.google.firebase.messaging.FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (task.isSuccessful && task.result != null) {
                    RequestPolling.storeToken(applicationContext, task.result)
                }
            }
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!managed) handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            OPEN_PHONE_FOCUS -> { focus.requestOpen(); return }
            OPEN_PHONE_USAGE -> { usage.openReport(); return }
            OPEN_USAGE_SHORTCUT -> { intent.getStringExtra(USAGE_APP_ID)?.let(usage::openShortcut); return }
        }
        val room = intent.getStringExtra(RequestPolling.EXTRA_REQUEST_ROOM)
        val requestId = intent.getStringExtra(RequestPolling.EXTRA_REQUEST_ID)
        if (room != null && requestId != null) {
            lifecycleScope.launch {
                val profile = withContext(Dispatchers.IO) {
                    profiles.ids().firstOrNull { id ->
                        runCatching { DeviceIdentity(applicationContext, id).remote()?.room }.getOrNull() == room
                    }
                }
                if (profile != null) {
                    showComputer(profile)
                    connection.openTimeRequest(room, requestId)
                }
            }
        } else intent.dataString?.let(connection::connectInvite)
    }

    private val scanLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val profile = scanningProfile
        scanningProfile = null
        if (result.resultCode == RESULT_OK && profile != null && profile in profiles.ids()) {
            showComputer(profile)
            val invitation = result.data?.getStringExtra(QrScannerActivity.INVITATION)
            if (invitation != null) connection.connectInvite(invitation)
            else if (result.data?.getBooleanExtra(QrScannerActivity.MANUAL_PAIRING, false) == true) {
                connection.requestManualPairing()
            }
        }
    }

    private fun launchQrScanner() {
        scanningProfile = activeId
        scanLauncher.launch(Intent(this, QrScannerActivity::class.java)
            .putExtra(QrScannerActivity.CODE_PAIRING_AVAILABLE, !connection.saved))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(SCANNING_PROFILE, scanningProfile)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        if (managed) return
        foreground = true
        activeConnection?.setForeground(true)
        focus.setForeground(true)
    }
    override fun onStop() {
        foreground = false
        activeConnection?.setForeground(false)
        if (!managed) focus.setForeground(false)
        super.onStop()
    }
    override fun onResume() {
        super.onResume()
        if (managed) return
        notificationsEnabled.value = NotificationManagerCompat.from(this).areNotificationsEnabled()
        usage.refreshIfOpened()
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationsEnabled.value = NotificationManagerCompat.from(this).areNotificationsEnabled()
    }
    private fun enableNotifications() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && !notificationsEnabled.value &&
            !getPreferences(MODE_PRIVATE).getBoolean("notificationAsked", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("notificationAsked", true).apply()
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName))
    }

    companion object {
        private const val SCANNING_PROFILE = "scanningComputerProfile"
        internal const val OPEN_PHONE_FOCUS = "com.kvieta.companion.OPEN_PHONE_FOCUS"
        internal const val OPEN_PHONE_USAGE = "com.kvieta.companion.OPEN_PHONE_USAGE"
        internal const val OPEN_USAGE_SHORTCUT = "com.kvieta.companion.OPEN_USAGE_SHORTCUT"
        internal const val USAGE_APP_ID = "com.kvieta.companion.USAGE_APP_ID"
    }
}
