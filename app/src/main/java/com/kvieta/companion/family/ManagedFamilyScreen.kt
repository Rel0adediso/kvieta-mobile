package com.kvieta.companion.family

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kvieta.companion.QrScannerActivity
import com.kvieta.companion.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ManagedFamilyScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val device = remember(context) { ManagedFamilyDevice(context) }
    val phoneId = remember(device) { device.phoneId }
    var status by remember { mutableStateOf<ManagedFamilyDevice.State?>(null) }
    var exact by remember { mutableStateOf(device.exactAlarmsAllowed) }
    var packages by remember { mutableStateOf<List<ManagedFamilyDevice.AppOption>>(emptyList()) }
    var pendingCode by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) pendingCode = it.data?.getStringExtra(QrScannerActivity.INVITATION)
    }

    fun apply(errorMessage: Int, change: () -> ManagedFamilyDevice.State) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { status = withContext(Dispatchers.IO) { change() } }
            catch (cancellation: CancellationException) { throw cancellation }
            catch (_: Exception) { error = errorMessage }
            finally { busy = false }
        }
    }

    LaunchedEffect(lifecycle, device) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            packages = withContext(Dispatchers.IO) { device.eligibleApps() }
            launch(Dispatchers.IO) {
                try { device.synchronizePlan() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { }
            }
            while (true) {
                if (!busy) {
                    status = withContext(Dispatchers.IO) { device.reconcile() }
                    exact = device.exactAlarmsAllowed
                }
                delay(if ((status?.openSeconds ?: 0) > 0) 1000 else 3000)
            }
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.family_child_title), style = MaterialTheme.typography.headlineMedium)
            val snapshot = status
            val today = snapshot?.active
            if (today != null) {
                Text(stringResource(R.string.family_shares, today.day.toString(), today.computerMinutes, today.phoneMinutes))
                val remainingMinutes = (snapshot.remainingSeconds / 60).toInt()
                Text(pluralStringResource(R.plurals.family_child_remaining, remainingMinutes, remainingMinutes),
                    style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.family_prepaid))
                if (snapshot.openSeconds > 0) {
                    Text(stringResource(R.string.family_open, snapshot.openSeconds / 60, snapshot.openSeconds % 60))
                    OutlinedButton(onClick = { apply(R.string.family_enforcement_error, device::close) }, enabled = !busy) {
                        Text(stringResource(R.string.family_close))
                    }
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (minutes in listOf(1, 5, 15)) {
                        val now = System.currentTimeMillis() / 1000L
                        Button(onClick = { apply(R.string.family_enforcement_error) { device.reserve(minutes) } },
                            enabled = !busy && exact && !snapshot.enforcementError &&
                                minutes * 60L <= minOf(today.endsAt - now, snapshot.remainingSeconds)) {
                            Text(stringResource(R.string.family_minutes, minutes))
                        }
                    }
                }
            } else Text(stringResource(R.string.family_no_quota))
            snapshot?.next?.let { Text(stringResource(R.string.family_next, it.day.toString(), it.phoneMinutes)) }
            if (snapshot?.enforcementError == true) {
                Text(stringResource(R.string.family_enforcement_error), color = MaterialTheme.colorScheme.error)
            }
            error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            if (!exact && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                OutlinedButton(onClick = {
                    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri())
                    if (runCatching { context.startActivity(intent) }.isFailure) error = R.string.family_enforcement_error
                }) { Text(stringResource(R.string.family_alarm_permission)) }
            }
            HorizontalDivider()
            if (device.hasPlanDelivery()) {
                OutlinedButton(enabled = !busy, onClick = {
                    apply(R.string.personal_plan_sync_error) {
                        device.synchronizePlan()
                        device.reconcile()
                    }
                }) { Text(stringResource(R.string.personal_plan_sync)) }
            }
            Text(stringResource(R.string.family_setup), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.family_device_id))
            SelectionContainer { Text(phoneId, style = MaterialTheme.typography.bodyMedium) }
            var showPackages by remember { mutableStateOf(false) }
            TextButton(onClick = { showPackages = !showPackages }) { Text(stringResource(R.string.family_app_packages)) }
            if (showPackages) {
                SelectionContainer { Column {
                    for (option in packages) Text("${option.name} · ${option.id}", style = MaterialTheme.typography.bodySmall)
                } }
            }
            Button(enabled = !busy, onClick = {
                scanner.launch(Intent(context, QrScannerActivity::class.java).putExtra(QrScannerActivity.FAMILY_BUDGET, true))
            }) { Text(stringResource(R.string.family_scan_hint)) }
            OutlinedTextField(code, { if (it.length <= 2800) code = it }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.family_code)) }, maxLines = 3)
            OutlinedButton(onClick = { pendingCode = code }, enabled = !busy && code.isNotBlank()) {
                Text(stringResource(R.string.family_import))
            }
        }
    }
    pendingCode?.let { raw ->
        AlertDialog(onDismissRequest = { pendingCode = null }, title = { Text(stringResource(R.string.family_import)) },
            text = { Text(stringResource(R.string.family_parent_confirm)) },
            confirmButton = { TextButton(onClick = {
                pendingCode = null
                code = ""
                apply(R.string.family_bad_code) { device.importGrant(raw) }
            }) { Text(stringResource(R.string.family_import)) } },
            dismissButton = { TextButton(onClick = { pendingCode = null }) { Text(stringResource(R.string.link_cancel)) } })
    }
}
