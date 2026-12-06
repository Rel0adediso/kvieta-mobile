package com.kvieta.companion.ui

import android.app.Activity
import android.app.KeyguardManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.kvieta.companion.R
import com.kvieta.companion.connection.*
import com.kvieta.companion.security.BiometricHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun ConnectionScreen(model: ConnectionModel, onBack: () -> Unit, onScanQr: (() -> Unit)? = null,
    showBack: Boolean = true, onEnableNotifications: (() -> Unit)? = null, notificationsEnabled: Boolean = false,
    onManualPairing: () -> Unit) {
    var settings by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(model.notificationRequestId) {
        if (model.notificationRequestId != null) settings = false
    }
    var confirmForget by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(Instant.now()) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = context as? Activity
    val authTitleAction = stringResource(R.string.biometric_prompt_remote_action)
    val authTitleTime = stringResource(R.string.biometric_prompt_grant_time)
    val authTitleRule = stringResource(R.string.biometric_prompt_save_rule)
    val authTitlePlan = stringResource(R.string.biometric_prompt_save_plan)
    val authTitleWebGuard = stringResource(R.string.biometric_prompt_web_guard)
    val authSubtitle = stringResource(R.string.biometric_prompt_subtitle)
    val usePinText = stringResource(R.string.use_pin_instead)
    val cancelText = stringResource(R.string.pin_cancel)
    var pendingAuthAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var deviceAuthAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showPinDialog by remember { mutableStateOf(false) }
    var authenticationUnavailable by remember { mutableStateOf(false) }
    var guardianPolicyAction by remember { mutableStateOf<((String) -> Unit)?>(null) }
    val deviceCredentialLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val action = deviceAuthAction
        deviceAuthAction = null
        if (result.resultCode == Activity.RESULT_OK) action?.invoke()
    }
    val requestAuthentication: (String, () -> Unit) -> Unit = { title, action ->
        val snapshot = model.snapshot
        val hasAdminPin = snapshot?.hasAdminPin == true
        val hasVerifiablePin = hasAdminPin && !snapshot?.adminPinSalt.isNullOrBlank() &&
            !snapshot?.adminPinHash.isNullOrBlank() && (snapshot?.adminPinIterations ?: 0) > 0
        val secureActivity = activity?.takeIf { BiometricHelper.isDeviceSecure(it) }
        val requireDeviceAuth = secureActivity != null &&
            (model.biometricAuthEnabled || hasAdminPin && !hasVerifiablePin)

        when {
            requireDeviceAuth && !hasVerifiablePin && Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> {
                @Suppress("DEPRECATION")
                val confirmation = secureActivity?.getSystemService(KeyguardManager::class.java)
                    ?.createConfirmDeviceCredentialIntent(title, authSubtitle)
                if (confirmation == null) authenticationUnavailable = true
                else if (deviceAuthAction == null) {
                    deviceAuthAction = action
                    deviceCredentialLauncher.launch(confirmation)
                }
            }
            requireDeviceAuth -> BiometricHelper.authenticate(
                activity = requireNotNull(secureActivity),
                title = title,
                subtitle = authSubtitle,
                negativeButtonText = if (hasVerifiablePin) usePinText else cancelText,
                allowDeviceCredential = !hasVerifiablePin,
                allowBiometrics = model.biometricAuthEnabled,
                onSuccess = action,
                onUsePin = {
                    if (hasVerifiablePin) {
                        pendingAuthAction = action
                        showPinDialog = true
                    }
                }
            )
            hasVerifiablePin -> {
                pendingAuthAction = action
                showPinDialog = true
            }
            hasAdminPin -> authenticationUnavailable = true
            else -> action()
        }
    }
    LaunchedEffect(Unit) { while (true) { delay(15000); now = Instant.now() } }
    BackHandler(settings) { settings = false }
    val busy = model.refreshing || model.decisionStatus == DecisionStatus.SENDING
    if (showBack) TextButton(onClick = onBack) { Text(stringResource(R.string.link_back)) }

    if (!model.saved) {
        Text(stringResource(R.string.link_title), style = MaterialTheme.typography.headlineLarge)
        Text(stringResource(R.string.link_instructions), color = MaterialTheme.colorScheme.onSurfaceVariant)
        KvietaPanel {
            Text(stringResource(R.string.pair_step_scan), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.connection_transport_hint), style = MaterialTheme.typography.bodyMedium)
            onScanQr?.let { scan ->
                Button(onClick = scan, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(stringResource(R.string.link_scan_qr))
                }
            }
        }
        TextButton(onClick = onManualPairing, enabled = !busy) { Text(stringResource(R.string.link_manual)) }
    }

    if (model.status == LinkStatus.WAITING) {
        KvietaPanel {
            Text(stringResource(if (model.code.isBlank()) R.string.relay_connecting_title else R.string.link_waiting), style = MaterialTheme.typography.titleLarge)
            if (model.code.isNotBlank()) {
                Text(model.code.chunked(4).joinToString(" "), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.link_compare))
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.relay_waiting_summary))
            }
            OutlinedButton(onClick = model::forget) { Text(stringResource(R.string.link_cancel)) }
        }
    } else if (model.snapshot != null) {
        if (model.status != LinkStatus.CONNECTED) {
            onScanQr?.let { scan ->
                OutlinedButton(onClick = scan, enabled = model.decisionStatus != DecisionStatus.SENDING,
                    modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.qr_reconnect)) }
            }
        }
        val guardianRequired = model.snapshot?.guardianSessionAuthorized == true
        val canAuthorizeSession = !guardianRequired || model.hasGuardianPairing
        val safeSessionAction: (String) -> Unit = { cmd ->
            if (guardianRequired) {
                if (canAuthorizeSession) guardianPolicyAction = { pin -> model.submitSessionAction(cmd, pin) }
            } else requestAuthentication(authTitleAction) {
                model.submitSessionAction(cmd)
            }
        }

        val safeDecision: (TimeRequest, Boolean, Int?) -> Unit = { req, approve, minutes ->
            if (guardianRequired) {
                if (canAuthorizeSession) guardianPolicyAction = { pin -> model.decide(req, approve, minutes, pin) }
            } else requestAuthentication(authTitleTime) {
                model.decide(req, approve, minutes)
            }
        }

        val family = model.snapshot?.mode == "Family"
        val notifiedRequest = model.notificationRequestId
        if (notifiedRequest != null && !model.refreshing && model.snapshot?.timeRequest?.id != notifiedRequest) {
            Text(stringResource(R.string.request_notification_unavailable), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = model::dismissTimeRequestNotification) { Text(stringResource(R.string.understood)) }
        }
        val canEditFamilyPolicy = !family || model.hasGuardianPairing
        if (!canEditFamilyPolicy || !canAuthorizeSession) Text(stringResource(R.string.family_policy_pair_again))
        model.commandStatus?.let { status ->
            Text(stringResource(when (status) {
                CommandStatus.SENDING -> R.string.remote_action_executing
                CommandStatus.SENT -> R.string.command_sent
                CommandStatus.APPLYING -> R.string.command_applying
                CommandStatus.APPLIED -> R.string.command_applied
                CommandStatus.PC_RETRYING -> R.string.command_pc_retrying
                CommandStatus.EXPIRED -> R.string.command_expired
                CommandStatus.FAILED -> R.string.command_failed
                CommandStatus.AWAITING_CONFIRMATION -> R.string.command_awaiting_confirmation
                CommandStatus.UNCONFIRMED -> R.string.command_unconfirmed
            }), style = MaterialTheme.typography.bodySmall)
        }

        if (model.snapshot?.timeApprover == true) {
            KvietaPanel {
                Text(model.snapshot!!.deviceName, style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.approver_role), style = MaterialTheme.typography.titleMedium)
                val request = model.snapshot?.timeRequest
                if (request == null) {
                    Text(stringResource(if (model.snapshot?.roleEnrolled == true) R.string.approver_empty else R.string.approver_waiting))
                }
                Row {
                    TextButton(onClick = model::refresh, enabled = !model.refreshing) { Text(stringResource(R.string.link_refresh)) }
                    TextButton(onClick = { settings = true }) { Text(stringResource(R.string.connection_settings)) }
                }
            }
            model.snapshot?.timeRequest?.let { request ->
                RequestCard(request, model.canSubmitTimeDecision && canAuthorizeSession, model.decisionStatus, now, safeDecision)
            }
        } else {
            val safeAppRuleSave: (String, String, Int) -> Unit = { name, modeStr, limit ->
                if (family) {
                    if (canEditFamilyPolicy) guardianPolicyAction = { pin -> model.submitAppRule(name, modeStr, limit, pin) }
                } else requestAuthentication(authTitleRule) {
                    model.submitAppRule(name, modeStr, limit)
                }
            }

            val safeBatchRuleSave: (List<String>, String, Int) -> Unit = { names, mode, limit ->
                if (family) {
                    if (canEditFamilyPolicy) guardianPolicyAction = { pin -> model.submitAppRules(names, mode, limit, pin) }
                } else requestAuthentication(authTitleRule) { model.submitAppRules(names, mode, limit) }
            }

            val safeWebGuardChange: (Boolean?, Boolean?, List<String>?, String?, String?) -> Unit = { enabled, safeSearch, domains, act, dom ->
                if (family) {
                    if (canEditFamilyPolicy) guardianPolicyAction = { pin ->
                        model.submitWebGuard(enabled, safeSearch, domains, act, dom, pin)
                    }
                } else requestAuthentication(authTitleWebGuard) {
                    model.submitWebGuard(enabled, safeSearch, domains, act, dom)
                }
            }

            val safeShortFormChange: (Boolean) -> Unit = { block ->
                if (family) {
                    if (canEditFamilyPolicy) guardianPolicyAction = { pin ->
                        model.submitWebGuard(guardianPin = pin, blockShortFormVideo = block)
                    }
                } else requestAuthentication(authTitleWebGuard) { model.submitWebGuard(blockShortFormVideo = block) }
            }

            model.snapshot?.pendingChange?.let { pending ->
                KvietaPanel {
                    Text(stringResource(R.string.personal_pc_pending), style = MaterialTheme.typography.titleMedium)
                    val date = formatInstant(pending.applyAfterUtc)
                    Text(stringResource(R.string.personal_pc_pending_time, date))
                    TextButton(enabled = model.canSubmitCommand, onClick = {
                        requestAuthentication(authTitlePlan) { model.cancelPendingChange(pending.id) }
                    }) { Text(stringResource(R.string.personal_pc_pending_cancel)) }
                }
            }

            DashboardContent(data = model.snapshot!!, connected = model.status == LinkStatus.CONNECTED,
                refreshing = model.refreshing, now = now, canDecide = model.canSubmitTimeDecision && canAuthorizeSession,
                commandAvailable = model.canSubmitCommand,
                sessionCommandAvailable = model.canSubmitCommand && canAuthorizeSession,
                notificationRequestId = notifiedRequest,
                onTabChanged = model::dismissTimeRequestNotification,
                decisionStatus = model.decisionStatus, onRefresh = model::refresh,
                onConnection = { settings = true }, onDecision = safeDecision,
                planSaving = model.planSaving, planSaved = model.planSaved, onPlanSave = { plan ->
                    if (family) {
                        if (canEditFamilyPolicy) guardianPolicyAction = { pin -> model.submitPlan(plan, pin) }
                    } else requestAuthentication(authTitlePlan) {
                        model.submitPlan(plan)
                    }
                },
                remoteActionExecuting = model.remoteActionExecuting,
                onSessionAction = safeSessionAction, ruleSaving = model.ruleSaving,
                onAppRuleSave = safeAppRuleSave,
                onBatchRuleSave = safeBatchRuleSave,
                batchRuleAvailable = model.snapshot?.appRuleBatchSupported == true && (!family || canEditFamilyPolicy),
                webGuardSaving = model.webGuardSaving,
                onWebGuardChange = safeWebGuardChange,
                onShortFormChange = safeShortFormChange,
                onTemporaryAllowanceChange = { allowance, remove ->
                    if (family && canEditFamilyPolicy) guardianPolicyAction = { pin ->
                        model.submitTemporaryAllowance(allowance, remove, pin)
                    }
                },
                canEditTemporaryAllowances = canEditFamilyPolicy && model.canSubmitCommand,
                onRenewFamilyWeek = { total, phone ->
                    if (family && canEditFamilyPolicy) guardianPolicyAction = { pin -> model.renewFamilyWeek(total, phone, pin) }
                })
        }
    } else if (model.status != LinkStatus.IDLE) {
        KvietaPanel {
            if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            if (model.localCodeAttempt && model.status == LinkStatus.OFFLINE && !model.saved) {
                Text(stringResource(R.string.link_code_failed), color = MaterialTheme.colorScheme.error)
            } else if (model.pairingIssue != null) {
                Text(stringResource(when (model.pairingIssue) {
                    PairingFailure.NETWORK -> R.string.pair_network_error
                    PairingFailure.CERTIFICATE -> R.string.pair_certificate_error
                    PairingFailure.REJECTED -> R.string.link_rejected
                    else -> R.string.pair_other_error
                }), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (model.pairingAddress.isNotEmpty()) Text(stringResource(R.string.pair_address, model.pairingAddress),
                    style = MaterialTheme.typography.bodySmall)
            } else Text(stringResource(when (model.status) {
                LinkStatus.REJECTED -> R.string.link_rejected
                LinkStatus.INVALID -> R.string.link_invalid
                LinkStatus.OFFLINE -> R.string.link_offline
                else -> R.string.link_loading
            }), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (model.saved) {
                onScanQr?.let { scan ->
                    Button(onClick = scan, enabled = model.decisionStatus != DecisionStatus.SENDING,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.qr_reconnect)) }
                    Text(stringResource(R.string.qr_reconnect_hint), style = MaterialTheme.typography.bodySmall)
                }
                if (model.status != LinkStatus.REJECTED) OutlinedButton(model::refresh, enabled = !busy) { Text(stringResource(R.string.link_refresh)) }
                TextButton(onClick = { settings = true }) { Text(stringResource(R.string.connection_settings)) }
            }
        }
    }

    if (settings) AlertDialog(onDismissRequest = { settings = false },
        title = { Text(stringResource(R.string.connection_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(model.snapshot?.deviceName ?: stringResource(R.string.link_computer), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(if (model.remoteEnabled) R.string.remote_ready else R.string.remote_setup_hint))
                if (model.snapshot?.mode == "Family") {
                    Text(stringResource(if (notificationsEnabled) R.string.notifications_on else R.string.notifications_off),
                        style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.notification_timing), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { onEnableNotifications?.invoke() }) {
                        Text(stringResource(if (notificationsEnabled) R.string.notification_settings else R.string.request_enable_notifications))
                    }
                }
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(stringResource(R.string.use_biometric_auth), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(R.string.use_biometric_auth_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = model.biometricAuthEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) model.updateBiometricAuth(true)
                            else requestAuthentication(authTitleAction) { model.updateBiometricAuth(false) }
                        }
                    )
                }
                HorizontalDivider()
                onScanQr?.let { scan ->
                    TextButton(onClick = { settings = false; scan() }, enabled = model.decisionStatus != DecisionStatus.SENDING) {
                        Text(stringResource(R.string.qr_reconnect))
                    }
                }
                TextButton(onClick = { confirmForget = true }, enabled = model.decisionStatus != DecisionStatus.SENDING) {
                    Text(stringResource(R.string.link_forget), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = { settings = false }) { Text(stringResource(R.string.understood)) } })
    if (confirmForget) AlertDialog(onDismissRequest = { confirmForget = false },
        title = { Text(stringResource(R.string.link_forget)) }, text = { Text(stringResource(R.string.link_forget_hint)) },
        confirmButton = { TextButton(onClick = { model.forget(); confirmForget = false; settings = false }) { Text(stringResource(R.string.link_forget)) } },
        dismissButton = { TextButton(onClick = { confirmForget = false }) { Text(stringResource(R.string.link_cancel)) } })
    if (model.replacementInvite != null) AlertDialog(onDismissRequest = model::cancelReplacement,
        title = { Text(stringResource(R.string.qr_replace_title)) },
        text = { Text(stringResource(if (model.saved) R.string.qr_replace_body else R.string.qr_pair_confirm_body)) },
        confirmButton = { TextButton(onClick = model::confirmReplacement) { Text(stringResource(R.string.link_connect)) } },
        dismissButton = { TextButton(onClick = model::cancelReplacement) { Text(stringResource(R.string.link_cancel)) } })
    if (authenticationUnavailable) AlertDialog(
        onDismissRequest = { authenticationUnavailable = false },
        text = { Text(stringResource(R.string.device_auth_required)) },
        confirmButton = {
            TextButton(onClick = { authenticationUnavailable = false }) { Text(stringResource(R.string.understood)) }
        }
    )
    guardianPolicyAction?.let { action ->
        KvietaPinDialog(
            onDismiss = { guardianPolicyAction = null },
            onVerifyPin = { pin ->
                if (!pin.matches(Regex("[0-9]{4,8}"))) false
                else {
                    guardianPolicyAction = null
                    action(pin)
                    true
                }
            },
            canUseBiometric = false,
            onUseBiometric = {}
        )
    }

    if (showPinDialog) {
        KvietaPinDialog(
            onDismiss = {
                showPinDialog = false
                pendingAuthAction = null
            },
            onVerifyPin = { enteredPin ->
                val salt = model.snapshot?.adminPinSalt
                val hash = model.snapshot?.adminPinHash
                val iterations = model.snapshot?.adminPinIterations ?: 0
                val valid = com.kvieta.companion.security.PinVerifier.verify(enteredPin, salt, hash, iterations)
                if (valid) {
                    showPinDialog = false
                    val act: (() -> Unit)? = pendingAuthAction
                    pendingAuthAction = null
                    act?.invoke()
                    true
                } else {
                    false
                }
            },
            canUseBiometric = activity != null && com.kvieta.companion.security.BiometricHelper.isDeviceSecure(activity) && model.biometricAuthEnabled,
            onUseBiometric = {
                showPinDialog = false
                val act: (() -> Unit)? = pendingAuthAction
                if (act != null && activity != null) {
                    com.kvieta.companion.security.BiometricHelper.authenticate(
                        activity = activity,
                        title = authTitleTime,
                        subtitle = authSubtitle,
                        negativeButtonText = usePinText,
                        onSuccess = {
                            pendingAuthAction = null
                            act()
                        },
                        onUsePin = {
                            showPinDialog = true
                        }
                    )
                }
            }
        )
    }
}

@Composable
fun AppIconBadge(
    name: String,
    iconBase64: String?,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 40.dp,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(12.dp)
) {
    val imageBitmap = key(iconBase64) {
        produceState<androidx.compose.ui.graphics.ImageBitmap?>(null) {
            if (!iconBase64.isNullOrBlank()) value = withContext(Dispatchers.Default) {
                try {
                    val bytes = Base64.decode(iconBase64, Base64.DEFAULT)
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    options.inJustDecodeBounds = false
                    options.inSampleSize = Integer.highestOneBit((maxOf(options.outWidth, options.outHeight) / 128).coerceAtLeast(1))
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
                } catch (_: IllegalArgumentException) { null }
            }
        }.value
    }

    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = shape,
        modifier = modifier.size(size)
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (imageBitmap != null) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = name,
                    modifier = Modifier.size(size * 0.72f)
                )
            } else {
                Text(
                    text = name.take(1).uppercase(Locale.getDefault()),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
fun DashboardContent(data: DesktopSnapshot, connected: Boolean, refreshing: Boolean, now: Instant,
    canDecide: Boolean, decisionStatus: DecisionStatus, onRefresh: () -> Unit, onConnection: () -> Unit,
    planSaving: Boolean = false, planSaved: Boolean = false, onPlanSave: (List<PlanDay>) -> Unit = {},
    remoteActionExecuting: Boolean = false, remoteActionMessage: String? = null,
    onSessionAction: (String) -> Unit = {}, ruleSaving: Boolean = false,
    onAppRuleSave: (String, String, Int) -> Unit = { _, _, _ -> },
    webGuardSaving: Boolean = false, webGuardMessage: String? = null,
    onWebGuardChange: (Boolean?, Boolean?, List<String>?, String?, String?) -> Unit = { _, _, _, _, _ -> },
    onShortFormChange: (Boolean) -> Unit = {},
    onTemporaryAllowanceChange: (TemporaryAllowance, Boolean) -> Unit = { _, _ -> },
    canEditTemporaryAllowances: Boolean = false,
    commandAvailable: Boolean = canDecide || data.mode == "Family",
    sessionCommandAvailable: Boolean = commandAvailable,
    notificationRequestId: String? = null,
    onTabChanged: () -> Unit = {},
    onRenewFamilyWeek: (Int, Int) -> Unit = { _, _ -> },
    batchRuleAvailable: Boolean = false,
    onBatchRuleSave: (List<String>, String, Int) -> Unit = { _, _, _ -> },
    onDecision: (TimeRequest, Boolean, Int?) -> Unit,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(notificationRequestId) {
        if (notificationRequestId != null) selectedTab = 0
    }
    var applicationSearch by rememberSaveable { mutableStateOf("") }
    val rulesAndUsage = remember(data.apps, data.appRules) {
        (data.apps + data.appRules.map { DesktopUsage(it.name, 0, it.dailyLimitMinutes, it.mode) })
            .distinctBy { it.name.lowercase(Locale.ROOT) }
    }
    var details by rememberSaveable { mutableStateOf(false) }
    var selectedAppForRule by remember { mutableStateOf<DesktopUsage?>(null) }
    var selectingApps by rememberSaveable { mutableStateOf(false) }
    var selectedApps by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var batchDraft by remember { mutableStateOf(emptyList<String>()) }
    var planDraft by remember(data.schedule) { mutableStateOf(data.schedule) }
    BackHandler(details) { details = false }
    val fresh = connected && !data.isStale(now)
    val family = data.mode == "Family"
    val visibleTab = if (!family && selectedTab == 5) 0 else selectedTab
    val editingRules = connected && commandAvailable && !ruleSaving
    val selectingBatch = batchRuleAvailable && selectingApps

    if (selectedAppForRule != null) {
        val app = selectedAppForRule!!
        AppRuleDialog(
            appName = app.name,
            iconBase64 = app.iconBase64,
            initialMode = app.mode,
            initialLimitMinutes = app.limitMinutes ?: 45,
            saving = ruleSaving || !commandAvailable || !connected,
            onDismiss = { selectedAppForRule = null },
            onSave = { mode, minutes ->
                onAppRuleSave(app.name, mode, minutes)
                selectedAppForRule = null
            }
        )
    }
    if (batchDraft.isNotEmpty()) {
        AppRuleDialog(
            batchCount = batchDraft.size,
            initialMode = "",
            initialLimitMinutes = 45,
            saving = !editingRules || !batchRuleAvailable,
            onDismiss = { batchDraft = emptyList() },
            onSave = { mode, minutes ->
                onBatchRuleSave(batchDraft, mode, minutes)
                batchDraft = emptyList()
                selectedApps = emptyList()
                selectingApps = false
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(if (family) R.string.dashboard_family else R.string.dashboard_today), style = MaterialTheme.typography.headlineLarge)
                Text(data.deviceName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onConnection) { Text(stringResource(R.string.connection_settings)) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (fresh) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline))
            Text(stringResource(if (fresh) R.string.snapshot_current else R.string.link_old_data),
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onRefresh, enabled = !refreshing && decisionStatus != DecisionStatus.SENDING) {
                Text(stringResource(if (refreshing) R.string.refreshing_short else R.string.refresh_short))
            }
        }

        ScrollableTabRow(
            selectedTabIndex = visibleTab,
            edgePadding = 0.dp,
            containerColor = Color.Transparent,
            divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)) }
        ) {
            val tabTitles = buildList {
                addAll(listOf(
                stringResource(R.string.tab_today),
                stringResource(R.string.tab_apps),
                stringResource(R.string.tab_web),
                stringResource(R.string.tab_reports),
                stringResource(R.string.tab_schedule)
                ))
                if (family) add(stringResource(R.string.family_requests_tab))
            }
            tabTitles.forEachIndexed { index, title ->
                Tab(
                    selected = visibleTab == index,
                    onClick = { selectedTab = index; onTabChanged() },
                    text = {
                        Text(
                            title,
                            fontWeight = if (visibleTab == index) FontWeight.Bold else FontWeight.Normal,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                )
            }
        }

        when (visibleTab) {
            0 -> {
                val request = data.timeRequest
                if (family && request != null && request.status !in setOf("Applied", "Rejected", "Expired")) {
                    RequestCard(request, canDecide && connected, decisionStatus, now, onDecision)
                }

                RemoteControlsCard(
                    data = data,
                    connected = connected && sessionCommandAvailable,
                    executing = remoteActionExecuting,
                    message = remoteActionMessage,
                    onAction = onSessionAction
                )

                SummaryCard(data, fresh)

                if (family && request?.status in setOf("Applied", "Rejected", "Expired")) {
                    RequestCard(request!!, canDecide, decisionStatus, now, onDecision)
                }

                KvietaPanel {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.usage_title), style = MaterialTheme.typography.titleLarge)
                            Text(stringResource(R.string.usage_description), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { details = !details }) { Text(stringResource(if (details) R.string.close_details else R.string.open_details)) }
                    }
                    data.apps.take(if (details) data.apps.size else 3).forEachIndexed { index, app ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            AppIconBadge(name = app.name, iconBase64 = app.iconBase64, size = 44.dp, shape = RoundedCornerShape(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(app.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                LinearProgressIndicator(
                                    progress = { (app.seconds.toFloat() / data.usedSeconds.coerceAtLeast(1)).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                                )
                                if (!details && index == 0) Text(stringResource(R.string.most_used), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(usageDuration(app.seconds), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    if (data.apps.isEmpty()) Text(stringResource(R.string.link_empty), style = MaterialTheme.typography.bodyMedium)
                    AnimatedVisibility(details) {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (data.weeklyUsage.isNotEmpty()) {
                                HorizontalDivider()
                                Text(stringResource(R.string.week_title), style = MaterialTheme.typography.titleMedium)
                                Text(usageDuration(data.weeklyUsage.sumOf { it.seconds }), style = MaterialTheme.typography.headlineSmall)
                                WeekChart(data.weeklyUsage)
                            }
                            Text(stringResource(R.string.measurement_note), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            1 -> {
                KvietaPanel {
                    Column(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.app_rules_title), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.app_rules_desc), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    OutlinedTextField(applicationSearch, { applicationSearch = it.take(80) },
                        label = { Text(stringResource(R.string.usage_app_search)) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    val matches = rulesAndUsage.filter { it.name.contains(applicationSearch.trim(), ignoreCase = true) }
                    if (matches.isEmpty()) Text(stringResource(if (rulesAndUsage.isEmpty()) R.string.link_empty
                        else R.string.usage_app_no_matches))
                    if (batchRuleAvailable && rulesAndUsage.size >= 2) {
                        TextButton(enabled = editingRules || selectingBatch, onClick = {
                            selectingApps = !selectingApps
                            selectedApps = emptyList()
                        }) {
                            Text(stringResource(if (selectingBatch) R.string.link_cancel else R.string.personal_pc_batch_select))
                        }
                        if (selectingBatch) {
                            val names = rulesAndUsage.map { it.name }.filter { it in selectedApps }
                            Button(enabled = editingRules && names.size >= 2, onClick = { batchDraft = names }) {
                                Text(pluralStringResource(R.plurals.personal_pc_batch_apply, names.size, names.size))
                            }
                            if (names.size == MAX_BATCH_APP_RULES) {
                                Text(stringResource(R.string.personal_pc_batch_limit, MAX_BATCH_APP_RULES),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    matches.forEach { app ->
                        val checked = app.name in selectedApps
                        val interaction = if (selectingBatch) Modifier.toggleable(
                            value = checked, enabled = editingRules && (checked || selectedApps.size < MAX_BATCH_APP_RULES),
                            role = Role.Checkbox,
                            onValueChange = { selected ->
                                selectedApps = if (selected) selectedApps + app.name else selectedApps - app.name
                            }
                        ) else Modifier.clickable(enabled = editingRules) { selectedAppForRule = app }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = interaction.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (selectingBatch) Checkbox(checked, onCheckedChange = null)
                                AppIconBadge(name = app.name, iconBase64 = app.iconBase64, size = 40.dp, shape = RoundedCornerShape(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(app.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(usageDuration(app.seconds), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }

                                val chipColor = when (app.mode) {
                                    "Blocked" -> MaterialTheme.colorScheme.error
                                    "Limited" -> MaterialTheme.colorScheme.tertiary
                                    else -> MaterialTheme.colorScheme.outline
                                }
                                val chipText = when (app.mode) {
                                    "Blocked" -> stringResource(R.string.app_rule_blocked)
                                    "Limited" -> stringResource(R.string.app_rule_limited, app.limitMinutes ?: 0)
                                    "ScheduleOnly" -> stringResource(R.string.personal_pc_schedule_only)
                                    "FocusBlocked" -> stringResource(R.string.personal_pc_focus_blocked)
                                    else -> stringResource(R.string.app_rule_unlimited)
                                }
                                Surface(
                                    color = chipColor.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        chipText,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = chipColor,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                WebGuardPanel(
                    data = data,
                    connected = connected && commandAvailable,
                    saving = webGuardSaving,
                    statusMessage = webGuardMessage,
                    onShortFormChange = onShortFormChange,
                    onChange = onWebGuardChange
                )
            }
            3 -> {
                KvietaPanel {
                    Text(stringResource(R.string.timeline_24h_title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.timeline_24h_desc), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    DayTimelineChart(data.hourlyUsage)
                }

                if (data.weeklyUsage.isNotEmpty()) {
                    KvietaPanel {
                        Text(stringResource(R.string.week_title), style = MaterialTheme.typography.titleLarge)
                        val totalWeeklySeconds = data.weeklyUsage.sumOf { it.seconds }
                        val avgDailySeconds = totalWeeklySeconds / data.weeklyUsage.size.coerceAtLeast(1)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                            Text(usageDuration(totalWeeklySeconds), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                            Text(stringResource(R.string.avg_daily_usage, usageDuration(avgDailySeconds)),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(8.dp))
                        WeekChart(data.weeklyUsage)
                    }
                }
            }
            4 -> {
                if (data.schedule.isNotEmpty()) {
                    KvietaPanel {
                        Text(stringResource(R.string.plan_title), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.plan_description), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        PlanEditor(planDraft, planSaving, planSaved, connected && commandAvailable,
                            onChange = { planDraft = it }, onSave = onPlanSave)
                    }
                } else {
                    KvietaPanel {
                        Text(stringResource(R.string.plan_title), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.link_empty), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        if (visibleTab == 5) {
            val pending = data.timeRequest?.takeIf { it.status !in setOf("Applied", "Rejected", "Expired") }
            if (pending != null) RequestCard(pending, canDecide && connected, decisionStatus, now, onDecision)
            KvietaPanel {
                Text(stringResource(R.string.family_requests_recent), style = MaterialTheme.typography.titleLarge)
                val history = data.recentTimeDecisions.ifEmpty {
                    data.timeRequest?.takeIf { it.status in setOf("Applied", "Rejected") }?.let {
                        listOf(TimeDecisionHistory(it.id, it.appliedAt ?: it.createdAt, it.status, it.grantedMinutes))
                    }.orEmpty()
                }
                if (history.isEmpty()) Text(stringResource(R.string.family_requests_empty))
                history.forEach { decision ->
                    HorizontalDivider()
                    Text(stringResource(if (decision.status == "Applied") R.string.request_live_applied else R.string.request_live_rejected))
                    decision.grantedMinutes?.let {
                        Text(stringResource(R.string.request_minutes, it), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(formatInstant(decision.decidedAt), style = MaterialTheme.typography.labelSmall)
                }
            }
            if (data.temporaryAllowanceSupported) FamilyRenewalPanel(data.familyBudget,
                connected && canEditTemporaryAllowances, onRenewFamilyWeek)
            if (data.temporaryAllowanceSupported)
                TemporaryAllowancesPanel(data.localDay, data.temporaryAllowances, connected && canEditTemporaryAllowances,
                    onTemporaryAllowanceChange)
        }
        Text(stringResource(R.string.link_observed, formatInstant(data.observedAt)), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PlanEditor(
    schedule: List<PlanDay>,
    saving: Boolean,
    saved: Boolean,
    canSave: Boolean,
    onChange: (List<PlanDay>) -> Unit,
    onSave: (List<PlanDay>) -> Unit
) {
    if (schedule.isEmpty()) return

    var selectedDayIndex by rememberSaveable { mutableIntStateOf(0) }
    val day = schedule.getOrElse(selectedDayIndex) { schedule.first() }

    val dayLabels = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")
    val fullDayNames = listOf("Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi", "Pazar")

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1. Day Selector Tab Bar / Chips
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            schedule.forEachIndexed { index, item ->
                val isSelected = selectedDayIndex == index
                val label = dayLabels.getOrElse(index) { item.day.take(3) }
                Surface(
                    onClick = { selectedDayIndex = index },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primary else if (item.enabled) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = if (isSelected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                        Box(
                            Modifier.size(4.dp).clip(CircleShape).background(
                                if (isSelected) MaterialTheme.colorScheme.onPrimary
                                else if (item.enabled) MaterialTheme.colorScheme.secondary
                                else Color.Transparent
                            )
                        )
                    }
                }
            }
        }

        // 2. Active Day Detail Card
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Header with day name and enabled switch
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            fullDayNames.getOrElse(selectedDayIndex) { day.day },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (day.enabled) "Kural açık · Kullanım süresi sınırlı" else "Kural kapalı · Serbest kullanım",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = day.enabled,
                        onCheckedChange = { value ->
                            onChange(schedule.toMutableList().also { it[selectedDayIndex] = day.copy(enabled = value) })
                        }
                    )
                }

                if (day.enabled) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    // Daily limit presets & input
                    Text("Günlük Süre Limiti", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(60 to "1 Saat", 120 to "2 Saat", 180 to "3 Saat", 240 to "4 Saat").forEach { (mins, text) ->
                            val isPreset = day.dailyLimitMinutes == mins
                            Surface(
                                onClick = {
                                    onChange(schedule.toMutableList().also { it[selectedDayIndex] = day.copy(dailyLimitMinutes = mins) })
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isPreset) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, if (isPreset) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.weight(1f).height(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isPreset) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isPreset) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = day.dailyLimitMinutes.toString(),
                        onValueChange = { value ->
                            val minutes = value.filter(Char::isDigit).take(4).toIntOrNull() ?: 0
                            onChange(schedule.toMutableList().also { it[selectedDayIndex] = day.copy(dailyLimitMinutes = minutes.coerceIn(0, 1440)) })
                        },
                        label = { Text("Özel Limit (Dakika)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )

                    // Time range
                    Text("İzin Verilen Saat Aralığı", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = day.from,
                            onValueChange = { value -> onChange(schedule.toMutableList().also { it[selectedDayIndex] = day.copy(from = value.take(5)) }) },
                            label = { Text(stringResource(R.string.plan_from)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = day.until,
                            onValueChange = { value -> onChange(schedule.toMutableList().also { it[selectedDayIndex] = day.copy(until = value.take(5)) }) },
                            label = { Text(stringResource(R.string.plan_until)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Quick Copy Helpers
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val updated = schedule.map { it.copy(enabled = day.enabled, from = day.from, until = day.until, dailyLimitMinutes = day.dailyLimitMinutes) }
                                onChange(updated)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("⚡ Tüm Günlere Kopyala", style = MaterialTheme.typography.labelSmall)
                        }

                        OutlinedButton(
                            onClick = {
                                val updated = schedule.mapIndexed { idx, item ->
                                    if (idx in 0..4) item.copy(enabled = day.enabled, from = day.from, until = day.until, dailyLimitMinutes = day.dailyLimitMinutes)
                                    else item
                                }
                                onChange(updated)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Pzt-Cum Uygula", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // 3. Save Button
        Button(
            onClick = { onSave(schedule) },
            enabled = canSave && !saving,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text(
                stringResource(if (saving) R.string.plan_saving else if (saved) R.string.plan_saved else R.string.plan_save),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall
            )
        }

        Text(
            stringResource(R.string.plan_safety),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun RemoteControlsCard(
    data: DesktopSnapshot,
    connected: Boolean,
    executing: Boolean,
    message: String?,
    onAction: (String) -> Unit
) {
    var showLockConfirm by remember { mutableStateOf(false) }

    if (showLockConfirm) {
        AlertDialog(
            onDismissRequest = { showLockConfirm = false },
            title = { Text(stringResource(R.string.remote_lock_now), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.remote_lock_confirm)) },
            confirmButton = {
                Button(
                    onClick = {
                        showLockConfirm = false
                        onAction("lock")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.remote_lock_now), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLockConfirm = false }) {
                    Text(stringResource(R.string.link_cancel))
                }
            }
        )
    }

    KvietaPanel {
        Text(stringResource(R.string.remote_controls_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(
            stringResource(R.string.remote_controls_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        val colors = MaterialTheme.colorScheme
        val (background, foreground, status) = when {
            data.isRemotelyLocked -> Triple(colors.errorContainer, colors.onErrorContainer, R.string.remote_status_locked)
            data.sessionState == "Paused" -> Triple(colors.tertiaryContainer, colors.onTertiaryContainer, R.string.remote_status_paused)
            data.sessionState == "Active" -> Triple(colors.primaryContainer, colors.onPrimaryContainer, R.string.remote_status_active)
            else -> Triple(colors.surfaceVariant, colors.onSurfaceVariant, when (data.sessionState) {
                "Ready" -> R.string.state_ready_short
                "TimeExpired" -> R.string.state_expired_short
                "OutsideSchedule" -> R.string.state_outside_short
                else -> R.string.link_state_unknown
            })
        }
        Surface(color = background, contentColor = foreground, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(status), modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.titleMedium)
        }

        if (executing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(4.dp))
            Text(
                stringResource(R.string.remote_action_executing),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (!message.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    message,
                    modifier = Modifier.padding(10.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Action Controls - Spacious, clearly readable, never truncated
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            if (data.isRemotelyLocked) {
                // When locked: Prominent unlock/resume button
                Button(
                    onClick = { onAction("resume") },
                    enabled = connected && !executing,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(stringResource(R.string.remote_resume), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimary)
                }
            } else if (data.sessionState == "Paused") {
                // When paused: Resume or Lock
                Button(
                    onClick = { onAction("resume") },
                    enabled = connected && !executing,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(stringResource(R.string.remote_resume), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimary)
                }

                OutlinedButton(
                    onClick = { showLockConfirm = true },
                    enabled = connected && !executing,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.remote_lock_now), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                // When active: Lock and Pause
                Button(
                    onClick = { showLockConfirm = true },
                    enabled = connected && !executing,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.remote_lock_now), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onError)
                }

                OutlinedButton(
                    onClick = { onAction("pause") },
                    enabled = connected && !executing,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(stringResource(R.string.remote_pause), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppRuleDialog(
    appName: String? = null,
    iconBase64: String? = null,
    batchCount: Int = 0,
    initialMode: String,
    initialLimitMinutes: Int,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (mode: String, limitMinutes: Int) -> Unit
) {
    var mode by remember { mutableStateOf(initialMode) }
    var limitMinutesText by remember { mutableStateOf(if (initialLimitMinutes > 0) initialLimitMinutes.toString() else "45") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (appName != null) {
                    AppIconBadge(name = appName, iconBase64 = iconBase64, size = 32.dp)
                    Text(stringResource(R.string.edit_rule_title, appName), maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else Text(pluralStringResource(R.plurals.personal_pc_batch_title, batchCount, batchCount))
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                for ((value, label) in listOf(
                    "Unlimited" to R.string.rule_mode_unlimited,
                    "Limited" to R.string.rule_mode_limited,
                    "ScheduleOnly" to R.string.personal_pc_schedule_only,
                    "FocusBlocked" to R.string.personal_pc_focus_blocked,
                    "Blocked" to R.string.rule_mode_blocked
                )) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected = mode == value, role = Role.RadioButton, onClick = { mode = value }),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        RadioButton(selected = mode == value, onClick = null)
                        Text(stringResource(label), color = if (value == "Blocked") MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurface)
                    }
                    if (value == "Limited") AnimatedVisibility(visible = mode == value) {
                        Column(Modifier.fillMaxWidth().padding(start = 32.dp, bottom = 8.dp)) {
                            OutlinedTextField(
                                value = limitMinutesText,
                                onValueChange = { limitMinutesText = it.filter(Char::isDigit).take(4) },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(stringResource(R.string.rule_limit_label)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (minutes in listOf(15, 30, 45, 60)) {
                                    FilterChip(selected = limitMinutesText == minutes.toString(),
                                        onClick = { limitMinutesText = minutes.toString() },
                                        label = { Text(stringResource(R.string.minutes, minutes)) })
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val minutes = limitMinutesText.toIntOrNull() ?: 45
                    onSave(mode, minutes)
                },
                enabled = !saving && mode.isNotEmpty() &&
                    (mode != "Limited" || limitMinutesText.toIntOrNull()?.let { it in 1..1440 } == true)
            ) {
                Text(stringResource(if (saving) R.string.rule_saving else R.string.rule_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.link_cancel))
            }
        }
    )
}

@Composable
private fun DayTimelineChart(hourlyUsage: List<HourlyUsage>) {
    val full24 = if (hourlyUsage.isEmpty()) {
        List(24) { HourlyUsage(it, 0L) }
    } else {
        val map = hourlyUsage.associateBy { it.hour }
        List(24) { map[it] ?: HourlyUsage(it, 0L) }
    }
    val maxSeconds = full24.maxOfOrNull { it.seconds }?.coerceAtLeast(60L) ?: 3600L

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().height(100.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            full24.forEach { bucket ->
                val fraction = (bucket.seconds.toFloat() / maxSeconds).coerceIn(0.04f, 1f)
                val isPeak = bucket.seconds > 0 && bucket.seconds == full24.maxOf { it.seconds }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(fraction)
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                        .background(if (isPeak) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = if (bucket.seconds > 0) 0.65f else 0.15f))
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("00:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("06:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("12:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("18:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("23:59", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SummaryCard(data: DesktopSnapshot, fresh: Boolean) {
    val family = data.mode == "Family" && data.remainingSeconds != null
    Surface(color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth()
            .padding(24.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(if (family) R.string.remaining else R.string.today_usage), modifier = Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(formatDay(data.localDay, "d MMM"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val showRing = maxWidth >= 260.dp && LocalDensity.current.fontScale <= 1.2f
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(usageDuration(if (family) data.remainingSeconds!! else data.usedSeconds),
                            fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = (-1).sp, fontWeight = FontWeight.SemiBold)
                        val secondary = if (family) data.sessionUsedSeconds else data.remainingSeconds
                        secondary?.let {
                            Text(stringResource(if (family) R.string.used_secondary else R.string.remaining_secondary, usageDuration(it)),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                    if (showRing) UsageRing(data, Modifier.size(96.dp))
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .16f))
            Text(stringResource(when (data.sessionState) {
                "Active" -> R.string.state_active_short
                "Paused" -> R.string.state_paused_short
                "Ready" -> R.string.state_ready_short
                "TimeExpired" -> R.string.state_expired_short
                "OutsideSchedule" -> R.string.state_outside_short
                else -> R.string.link_state_unknown
            }), style = MaterialTheme.typography.bodyMedium)
            if (!fresh) Text(stringResource(R.string.offline_summary_hint), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            data.focusRemainingSeconds?.let { Text(stringResource(R.string.focus_remaining, usageDuration(it)), style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
private fun UsageRing(data: DesktopSnapshot, modifier: Modifier) {
    val total = data.usedSeconds.coerceAtLeast(1)
    val colors = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.tertiary)
    val track = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .15f)
    val description = stringResource(if (data.mode == "Family" && data.remainingSeconds != null)
        R.string.remaining_ring_description else R.string.usage_ring_description)
    Canvas(modifier.semantics { contentDescription = description }) {
        val stroke = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Butt)
        val inset = 6.dp.toPx()
        val arcSize = androidx.compose.ui.geometry.Size(size.width - 2 * inset, size.height - 2 * inset)
        val top = androidx.compose.ui.geometry.Offset(inset, inset)
        drawArc(track, 0f, 360f, false, top, arcSize, style = stroke)
        var start = -90f
        val portions = if (data.mode == "Family" && data.remainingSeconds != null) {
            val remaining = data.remainingSeconds.coerceAtLeast(0)
            val budget = (remaining + (data.sessionUsedSeconds ?: 0).coerceAtLeast(0)).coerceAtLeast(1)
            listOf(remaining.toFloat() / budget)
        } else data.apps.map { it.seconds.toFloat() / total }
        portions.forEachIndexed { index, portion ->
            val sweep = (portion * 360).coerceIn(0f, (360f - (start + 90)).coerceAtLeast(0f))
            if (sweep > 1) drawArc(colors[index % colors.size], start, (sweep - 3).coerceAtLeast(1f), false, top, arcSize, style = stroke)
            start += sweep
        }
    }
}

@Composable
private fun WeekChart(days: List<DesktopDay>) {
    val max = days.maxOfOrNull { it.seconds }?.coerceAtLeast(1) ?: 1L
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        days.forEach { day ->
            val description = formatDay(day.day, "EEEE d MMM") + ": " + usageDuration(day.seconds)
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = description },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight((day.seconds.toFloat() / max).coerceIn(0f, 1f))
                        .clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.primary))
                }
                Text(formatDay(day.day, "EE").take(2), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun RequestCard(request: TimeRequest, canDecide: Boolean, decisionStatus: DecisionStatus, now: Instant,
    onDecision: (TimeRequest, Boolean, Int?) -> Unit) {
    var selected by rememberSaveable(request.id) { mutableIntStateOf(request.requestedMinutes) }
    var custom by rememberSaveable(request.id) { mutableStateOf(false) }
    var customText by rememberSaveable(request.id) { mutableStateOf(request.requestedMinutes.toString()) }
    val pending = request.isPending(now)
    val expired = request.status == "Pending" && !pending
    KvietaPanel {
        Text(stringResource(R.string.request_eyebrow), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.request_live_title, request.requestedMinutes), style = MaterialTheme.typography.titleLarge)
        if (request.note.isNotBlank()) Text("“" + request.note + "”", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(when {
            expired -> R.string.request_live_expired
            request.status == "ApprovalSent" -> R.string.request_approval_sent
            request.status == "RejectionSent" -> R.string.request_rejection_sent
            request.status in setOf("ApprovedAwaitingDevice", "Applying") -> R.string.request_live_waiting_pc
            request.status == "Applied" -> R.string.request_live_applied
            request.status == "Rejected" -> R.string.request_live_rejected
            request.status == "Pending" -> R.string.request_live_pending
            else -> R.string.request_live_expired
        }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (pending) {
            Text(stringResource(R.string.request_expires, formatInstant(request.expiresAt)), style = MaterialTheme.typography.labelSmall)
            if (!canDecide) Text(stringResource(R.string.request_live_offline), color = MaterialTheme.colorScheme.error)
            else {
                val sending = decisionStatus == DecisionStatus.SENDING
                val retry = decisionStatus == DecisionStatus.FAILED
                if (!retry) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15, 30, 60).forEach { minutes ->
                            FilterChip(selected = !custom && selected == minutes, onClick = { selected = minutes; custom = false },
                                enabled = !sending, label = { Text(stringResource(R.string.request_minutes, minutes)) })
                        }
                        FilterChip(selected = custom, onClick = { custom = !custom }, enabled = !sending,
                            label = { Text(stringResource(R.string.request_custom)) })
                    }
                    AnimatedVisibility(custom) {
                        OutlinedTextField(customText, { customText = it.filter(Char::isDigit).take(3) }, modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.request_custom)) }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            supportingText = { Text(stringResource(R.string.request_range)) })
                    }
                }
                val duration = if (custom) customText.toIntOrNull() else selected
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onDecision(request, true, duration) },
                    enabled = !sending && (retry || duration?.let { it in 1..180 } == true),
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(if (retry) R.string.retry_decision else if (sending) R.string.request_sending else R.string.approve_minutes, duration ?: 0))
                }
                if (!retry) TextButton(onClick = { onDecision(request, false, null) }, enabled = !sending,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.request_reject)) }
                }
                if (retry) Text(stringResource(R.string.request_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
fun WebGuardPanel(
    data: DesktopSnapshot,
    connected: Boolean,
    saving: Boolean,
    statusMessage: String?,
    onShortFormChange: (Boolean) -> Unit = {},
    onChange: (webGuardEnabled: Boolean?, safeSearchEnforced: Boolean?, blockedDomains: List<String>?, action: String?, domain: String?) -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var domainToAdd by remember { mutableStateOf("") }
    var domainError by remember { mutableStateOf<String?>(null) }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false; domainToAdd = ""; domainError = null },
            title = { Text(stringResource(R.string.web_guard_add_domain)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.web_guard_domain_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = domainToAdd,
                        onValueChange = {
                            domainToAdd = it.trim().lowercase(Locale.getDefault())
                                .replace("https://", "")
                                .replace("http://", "")
                                .replace("/", "")
                            domainError = null
                        },
                        label = { Text("Web Adresi / Alan Adı") },
                        singleLine = true,
                        isError = domainError != null,
                        supportingText = domainError?.let { { Text(it) } },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleaned = domainToAdd.trim().lowercase(Locale.getDefault())
                        if (cleaned.isBlank() || !cleaned.contains(".")) {
                            domainError = "Geçerli bir alan adı girin (örn: tiktok.com)"
                            return@Button
                        }
                        onChange(null, null, null, "add-domain", cleaned)
                        showAddDialog = false
                        domainToAdd = ""
                        domainError = null
                    },
                    enabled = !saving && connected
                ) {
                    Text("Engelle")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false; domainToAdd = ""; domainError = null }) {
                    Text(stringResource(R.string.link_cancel))
                }
            }
        )
    }

    KvietaPanel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.web_guard_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.web_guard_desc), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (saving) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        }

        if (statusMessage != null) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = statusMessage,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.web_guard_enable), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.web_guard_enable_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = data.webGuardEnabled,
                    onCheckedChange = { checked ->
                        onChange(checked, null, null, null, null)
                    },
                    enabled = connected && !saving
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.web_guard_safesearch), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.web_guard_safesearch_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = data.safeSearchEnforced,
                    onCheckedChange = { checked ->
                        val enableGuard = if (checked && !data.webGuardEnabled) true else null
                        onChange(enableGuard, checked, null, null, null)
                    },
                    enabled = connected && !saving
                )
            }
        }

        data.blockShortFormVideo?.let { blocked ->
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.personal_pc_short_form), modifier = Modifier.weight(1f))
                Switch(checked = blocked, onCheckedChange = onShortFormChange, enabled = connected && !saving)
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.web_guard_blocked_domains), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "${data.blockedWebDomains.size} web sitesi engelli",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FilledTonalButton(
                onClick = { showAddDialog = true },
                enabled = connected && !saving,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text("+ " + stringResource(R.string.web_guard_add_domain))
            }
        }

        if (data.blockedWebDomains.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    stringResource(R.string.web_guard_empty),
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                data.blockedWebDomains.forEach { domain ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.size(32.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("⛔", fontSize = 14.sp)
                                }
                            }
                            Text(
                                domain,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    onChange(null, null, null, "remove-domain", domain)
                                },
                                enabled = connected && !saving,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Text("✕", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun KvietaPanel(padding: Dp? = null, spacing: Dp? = null, content: @Composable ColumnScope.() -> Unit) {
    val compact = LocalConfiguration.current.screenWidthDp < 480
    val contentPadding = padding ?: if (compact) 16.dp else 22.dp
    val itemSpacing = spacing ?: if (compact) 8.dp else 12.dp
    Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f))) {
        Column(Modifier.fillMaxWidth().padding(contentPadding), verticalArrangement = Arrangement.spacedBy(itemSpacing), content = content)
    }
}

@Composable
fun usageDuration(seconds: Long): String {
    if (seconds in 1..59) return stringResource(R.string.less_than_minute)
    val minutes = (seconds.coerceAtLeast(0) / 60).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    return if (minutes >= 60) stringResource(R.string.hours_minutes, minutes / 60, minutes % 60)
    else stringResource(R.string.minutes, minutes)
}

private fun formatInstant(value: String): String = runCatching {
    Instant.parse(value).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM · HH:mm", Locale.getDefault()))
}.getOrDefault("—")

private fun formatDay(value: String, pattern: String): String = runCatching {
    LocalDate.parse(value).format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
}.getOrDefault(value)
