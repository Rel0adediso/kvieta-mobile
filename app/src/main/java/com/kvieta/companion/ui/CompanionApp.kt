package com.kvieta.companion.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import kotlinx.coroutines.launch
import com.kvieta.companion.R
import com.kvieta.companion.connection.ConnectionModel
import com.kvieta.companion.focus.FocusHome
import com.kvieta.companion.focus.FocusModel
import com.kvieta.companion.usage.PersonalHome
import com.kvieta.companion.usage.PersonalDataDialog
import com.kvieta.companion.usage.PersonalSettingsDialog
import com.kvieta.companion.usage.PhoneUsageHome
import com.kvieta.companion.usage.PhoneUsageModel
import com.kvieta.companion.usage.UsageShortcutPrompt

@Composable
fun CompanionApp(
    connection: ConnectionModel? = null,
    onScanQr: (() -> Unit)? = null,
    onEnableNotifications: (() -> Unit)? = null,
    notificationsEnabled: Boolean = false,
    focus: FocusModel? = null,
    usage: PhoneUsageModel? = null,
    computerProfile: String = "",
    onChooseComputer: (() -> Unit)? = null,
    openComputerInitially: Boolean = false,
) {
    var connecting by rememberSaveable { mutableStateOf(false) }
    var manualPairing by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<Screen?>(null) }
    var options by rememberSaveable { mutableStateOf(false) }
    var dataSettings by rememberSaveable { mutableStateOf(false) }
    val root = if (focus != null && usage != null && (connection == null || connection.ready && !connection.saved))
        Screen.Today else Screen.Computer
    val default = when {
        openComputerInitially -> Screen.Computer
        focus?.data?.active != null -> Screen.Focus
        else -> root
    }
    val current = selected ?: default
    val showingFocus = current == Screen.Focus
    val showingToday = current == Screen.Today
    val savedScreens = rememberSaveableStateHolder()
    val compactLayout = LocalConfiguration.current.screenWidthDp < 480
    val computerScroll = rememberScrollState()
    val focusScroll = rememberScrollState()
    val todayScroll = rememberScrollState()
    val usageScroll = rememberScrollState()
    val inUsage = usage?.openRequested == true
    val scroll = when {
        inUsage -> usageScroll
        showingFocus -> focusScroll
        showingToday -> todayScroll
        else -> computerScroll
    }
    DisposableEffect(usage, showingToday, inUsage) {
        usage?.setTodayVisible(showingToday && !inUsage)
        onDispose { usage?.setTodayVisible(false) }
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(focus?.loading, connection?.ready) {
        if (focus?.loading == false && connection?.ready != false && selected == null) {
            selected = default
        }
    }
    LaunchedEffect(connection?.manualPairingRequested) {
        if (connection?.manualPairingRequested == true) {
            connection.consumeManualPairingRequest()
            selected = Screen.Computer
            usage?.closeReport()
            manualPairing = !connection.saved
        }
    }
    LaunchedEffect(connection?.saved, connection?.input) {
        if (connection?.saved == true) connecting = false
        else if (!connection?.input.isNullOrBlank()) connecting = true
    }
    LaunchedEffect(connection?.notificationRequestId) {
        if (connection?.notificationRequestId != null) {
            selected = Screen.Computer
            usage?.closeReport()
            computerScroll.scrollTo(0)
        }
    }
    LaunchedEffect(connection?.replacementInvite) {
        if (connection?.replacementInvite != null) {
            selected = Screen.Computer
            usage?.closeReport()
        }
    }
    LaunchedEffect(focus?.openRequested) {
        if (focus?.openRequested == true) {
            usage?.closeReport()
            selected = Screen.Focus
            focus.consumeOpenRequest()
            focusScroll.scrollTo(0)
        }
    }
    val incoming = connection?.pendingFocusTransfer
    LaunchedEffect(incoming, focus?.loading, focus?.data?.active?.id) {
        if (focus?.loading == true) return@LaunchedEffect
        val imported = when (incoming?.destination) {
            "phone" -> focus?.receiveFromComputer(incoming) == true
            "desktop" -> focus?.finishTransferToDesktop(incoming.focusId) == true
            else -> false
        }
        if (incoming != null && imported) {
            usage?.closeReport()
            selected = Screen.Focus
            connection?.acknowledgeFocusTransfer(incoming.decisionId)
            focusScroll.scrollTo(0)
        }
    }
    val pairingOpen = connecting && connection?.saved != true
    BackHandler(enabled = inUsage || pairingOpen || current != root) {
        when {
            inUsage -> usage?.closeReport()
            pairingOpen && current == Screen.Computer -> {
                connection?.cancelReplacement()
                connecting = false
            }
            else -> selected = root
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (focus != null && usage != null) {
                KvietaBottomBar {
                    KvietaBottomItem(selected = !inUsage && showingToday, icon = R.drawable.ic_today, label = R.string.personal_today) {
                        usage.closeReport()
                        selected = Screen.Today
                    }
                    KvietaBottomItem(selected = !inUsage && showingFocus, icon = R.drawable.ic_focus, label = R.string.focus_heading) {
                        usage.closeReport()
                        selected = Screen.Focus
                    }
                    KvietaBottomItem(selected = inUsage, icon = R.drawable.ic_usage, label = R.string.usage_nav) {
                        if (!inUsage) usage.openReport()
                    }
                    KvietaBottomItem(selected = !inUsage && current == Screen.Computer,
                        icon = R.drawable.ic_computer, label = R.string.focus_pc_nav) {
                        usage.closeReport()
                        selected = Screen.Computer
                    }
                }
            }
        },
    ) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()
                .wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 600.dp).fillMaxWidth()
                .verticalScroll(scroll).padding(horizontal = if (compactLayout) 16.dp else 20.dp,
                    vertical = if (compactLayout) 10.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (compactLayout) 12.dp else 16.dp),
        ) {
            if (!inUsage && !showingToday && !showingFocus) Row(
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Image(painterResource(R.drawable.ic_kvieta), contentDescription = null, modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
                Text("Kvieta", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                if (onChooseComputer != null && current == Screen.Computer) {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onChooseComputer) { Text(stringResource(R.string.computers_title)) }
                }
            }
            val update = connection?.updateInfo
            if (update?.isAvailable == true) {
                val context = androidx.compose.ui.platform.LocalContext.current
                val unavailable = stringResource(R.string.update_no_browser)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().clickable {
                        val targetUrl = update.apkDownloadUrl ?: update.releaseUrl
                        try {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(targetUrl)))
                        } catch (_: android.content.ActivityNotFoundException) {
                            scope.launch { snackbar.showSnackbar(unavailable) }
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.update_available_title), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(stringResource(R.string.update_available_body, update.latestVersionName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                        }
                        Text(stringResource(R.string.update_download_action), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
            when {
                usage?.openRequested == true -> {
                    savedScreens.SaveableStateProvider("usage") {
                        PhoneUsageHome(usage, onEnableNotifications, notificationsEnabled, connection?.snapshot, computerProfile)
                    }
                }
                showingToday && usage != null && focus != null -> {
                    savedScreens.SaveableStateProvider("today") {
                        PersonalHome(usage, focus, openFocus = { selected = Screen.Focus }, openUsage = usage::openReport,
                            openSettings = { options = true })
                    }
                }
                showingFocus && focus != null -> {
                    savedScreens.SaveableStateProvider("focus") { FocusHome(focus, connection) }
                }
                connection == null -> Welcome(onConnect = {}, onScanQr = onScanQr)
                !connection.ready -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                connection.saved -> {
                    ConnectionScreen(connection, onBack = {}, onScanQr = onScanQr, showBack = false,
                        onEnableNotifications = onEnableNotifications, notificationsEnabled = notificationsEnabled,
                        onManualPairing = { manualPairing = true })
                }
                connecting || connection.replacementInvite != null ->
                    ConnectionScreen(connection, onBack = {
                        connection.cancelReplacement()
                        connecting = false
                    }, onScanQr = onScanQr, onManualPairing = { manualPairing = true })
                else -> {
                    Welcome(onConnect = { selected = Screen.Computer; manualPairing = true }, onScanQr = onScanQr)
                }
            }
            if (usage != null) UsageShortcutPrompt(usage, notificationsEnabled, onEnableNotifications)
        }
    }
    if (options && usage != null) {
        PersonalSettingsDialog(usage, connection, notificationsEnabled, onEnableNotifications,
            openData = { options = false; dataSettings = true },
            openUsage = { options = false; usage.openReport() },
            dismiss = { options = false })
    }
    if (dataSettings && usage != null && focus != null) {
        PersonalDataDialog(usage, focus) { dataSettings = false }
    }
    if (manualPairing && connection != null) {
        ManualPairingDialog(
            onConnect = { value ->
                connection.connectWithLocalCode(value)
                manualPairing = false
                connecting = true
            },
            onDismiss = { manualPairing = false },
        )
    }
}

private enum class Screen { Today, Focus, Computer }

@Composable
private fun ManualPairingDialog(onConnect: (String) -> Unit, onDismiss: () -> Unit) {
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.link_manual)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.link_code_help))
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter { char -> char in '0'..'9' }.take(6) },
                    label = { Text(stringResource(R.string.link_input)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            Button(enabled = code.length == 6, onClick = { onConnect(code) }) {
                Text(stringResource(R.string.link_connect))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.link_cancel)) } },
    )
}

@Composable
private fun Welcome(onConnect: () -> Unit, onScanQr: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val ink = colors.onPrimaryContainer
    Surface(shape = MaterialTheme.shapes.large, color = colors.primaryContainer, contentColor = ink) {
        Box(Modifier.fillMaxWidth()) {
            Canvas(Modifier.matchParentSize()) {
                val radius = 86.dp.toPx()
                val center = Offset(size.width - 18.dp.toPx(), 12.dp.toPx())
                for (ring in 1..3) {
                    drawCircle(ink.copy(alpha = .12f), radius * ring / 3, center, style = Stroke(1.dp.toPx()))
                }
                drawArc(colors.primary, 108f, 46f, false,
                    Offset(center.x - radius, center.y - radius), Size(radius * 2, radius * 2),
                    style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            }
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = CircleShape, color = ink.copy(alpha = .12f)) {
                    Icon(painterResource(R.drawable.ic_computer), null, Modifier.padding(10.dp).size(24.dp), tint = ink)
                }
                Text(stringResource(R.string.connect_title), modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineLarge)
                Text(stringResource(R.string.qr_connection_hint), style = MaterialTheme.typography.bodyLarge,
                    color = ink)
                if (onScanQr != null) {
                    Button(onClick = onScanQr, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        shape = MaterialTheme.shapes.medium) {
                        Text(stringResource(R.string.link_scan_qr))
                    }
                }
                TextButton(onClick = onConnect, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(contentColor = ink)) {
                    Text(stringResource(R.string.link_manual))
                }
            }
        }
    }
    Text(stringResource(R.string.privacy_note), modifier = Modifier.padding(horizontal = 4.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Preview(showBackground = true, locale = "tr", widthDp = 380)
@Composable
private fun WelcomePreview() { KvietaTheme { CompanionApp() } }
