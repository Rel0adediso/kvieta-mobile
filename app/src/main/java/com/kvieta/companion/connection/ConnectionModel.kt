package com.kvieta.companion.connection

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.util.Base64

enum class LinkStatus { IDLE, CONNECTING, WAITING, CONNECTED, OFFLINE, REJECTED, INVALID }
enum class DecisionStatus { IDLE, SENDING, SENT, FAILED }
enum class CommandStatus { SENDING, SENT, APPLYING, APPLIED, PC_RETRYING, EXPIRED, FAILED, AWAITING_CONFIRMATION, UNCONFIRMED }
enum class PairingFailure { NETWORK, CERTIFICATE, REJECTED, OTHER }

internal fun pairingFailure(error: Exception): PairingFailure = when (error) {
    is DesktopRejected -> PairingFailure.REJECTED
    is javax.net.ssl.SSLException -> PairingFailure.CERTIFICATE
    is java.io.IOException -> PairingFailure.NETWORK
    else -> PairingFailure.OTHER
}

class ConnectionModel @JvmOverloads constructor(application: Application,
    private val identity: CompanionIdentity = DeviceIdentity(application),
    private val readRelay: (RelaySettings, Long, (Long) -> Unit) -> DesktopSnapshot = RelayClient::snapshot,
    private val sendRelay: (RelaySettings, PendingDecision) -> Unit = RelayClient::sendPreparedDecision,
) : AndroidViewModel(application) {
    private val client = DesktopClient(identity, onRemote = identity::saveRemote)
    // Pairing, refresh, decision and forgetting share one operation gate. Refresh never cancels a decision.
    private val operations = Mutex()
    private val initialized = CompletableDeferred<Unit>()
    private var active: DesktopConnection? = null
    private var polling: Job? = null
    private var requestJob: Job? = null
    private var outgoing by mutableStateOf<PendingDecision?>(null)
    private var submittingAction by mutableStateOf<String?>(null)
    var commandStatus by mutableStateOf<CommandStatus?>(null); private set
    var notificationRequestId by mutableStateOf<String?>(null); private set
    private val remoteReady get() = remoteAvailable && status == LinkStatus.CONNECTED && snapshot?.isStale() == false
    private val readyToSend get() = remoteReady && outgoing == null && submittingAction == null
    val canSubmitCommand get() = readyToSend && snapshot?.timeApprover != true
    val canSubmitTimeDecision get() = remoteReady && (snapshot?.timeApprover != true || snapshot?.roleEnrolled == true) && (readyToSend ||
        outgoing?.let { it.isTimeDecision && it.requestId == snapshot?.timeRequest?.id } == true)
    val pendingFocusTransfer get() = snapshot?.focusTransfer?.takeIf {
        outgoing?.isFocusHandoff == true && outgoing?.id == it.decisionId &&
            outgoing?.action == "focus-to-${it.destination}"
    }
    val waitingForFocusTransfer get() = outgoing?.isFocusHandoff == true
    val focusTransferInProgress get() = waitingForFocusTransfer || submittingAction?.startsWith("focus-to-") == true
    val canSendFocusToDesktop get() = canSubmitCommand && snapshot?.mode == "Personal" &&
        snapshot?.desktopFocusHandoffSupported == true && snapshot?.activeDesktopFocusId == null
    var input by mutableStateOf(""); private set
    var status by mutableStateOf(LinkStatus.IDLE); private set
    var snapshot by mutableStateOf<DesktopSnapshot?>(null); private set
    var code by mutableStateOf(""); private set
    var saved by mutableStateOf(false); private set
    var ready by mutableStateOf(false); private set
    var refreshing by mutableStateOf(false); private set
    var decisionStatus by mutableStateOf(DecisionStatus.IDLE); private set
    var hasGuardianPairing by mutableStateOf(false); private set
    var remoteAvailable by mutableStateOf(false); private set
    var remoteEnabled by mutableStateOf(false); private set
    var replacementInvite by mutableStateOf<String?>(null); private set
    var pairingIssue by mutableStateOf<PairingFailure?>(null); private set
    var pairingAddress by mutableStateOf(""); private set
    val planSaving get() = submittingAction == "update-plan"
    var planSaved by mutableStateOf(false); private set
    val remoteActionExecuting get() = submittingAction == "session-action"
    val ruleSaving get() = submittingAction == "update-app-rule" || submittingAction == "update-app-rules"
    val webGuardSaving get() = submittingAction == "update-web-guard"
    var biometricAuthEnabled by mutableStateOf(identity.isBiometricEnabled()); private set
    var updateInfo by mutableStateOf<MobileUpdateInfo?>(null); private set

    fun updateBiometricAuth(enabled: Boolean) {
        identity.setBiometricEnabled(enabled)
        biometricAuthEnabled = enabled
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val curVer = try {
                app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "1.1"
            } catch (_: Exception) {
                "1.1"
            }
            updateInfo = withContext(Dispatchers.IO) {
                MobileUpdateChecker.checkForUpdate(curVer)
            }
        }
    }

    init {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    active = identity.connection()
                    outgoing = identity.pendingDecision()
                }
                expirePendingDecision()
                outgoing?.let { commandStatus = if (it.sent) CommandStatus.SENT else CommandStatus.AWAITING_CONFIRMATION }
                readRemoteState()
                saved = active != null || remoteEnabled
                snapshot = withContext(Dispatchers.IO) { identity.cached() }?.copy(stale = true)?.let(::displayTimeDecision)
                if (saved) status = if (snapshot != null) LinkStatus.CONNECTED else LinkStatus.OFFLINE else snapshot = null
            } catch (ex: CancellationException) { throw ex }
            catch (_: Exception) { status = LinkStatus.OFFLINE }
            finally { ready = true; initialized.complete(Unit) }
        }
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val curVer = try {
                    app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "1.1"
                } catch (_: Exception) {
                    "1.1"
                }
                val info = withContext(Dispatchers.IO) {
                    MobileUpdateChecker.checkForUpdate(curVer)
                }
                updateInfo = info
            } catch (_: Exception) { }
        }
    }

    fun setForeground(foreground: Boolean) {
        polling?.cancel()
        if (!foreground) return
        polling = viewModelScope.launch {
            initialized.await()
            while (isActive) {
                if (saved && requestJob?.isActive != true && status != LinkStatus.REJECTED) refreshOnce()
                val hasPending = snapshot?.timeRequest?.isPending() == true
                delay(if (hasPending) 4000 else 8000)
            }
        }
    }

    fun edit(value: String) { if (!refreshing) input = value.take(2048) }
    var manualPairingRequested by mutableStateOf(false); private set

    fun requestManualPairing() { manualPairingRequested = true }
    fun consumeManualPairingRequest() { manualPairingRequested = false }

    fun connectInvite(value: String) {
        viewModelScope.launch {
            initialized.await()
            if (submittingAction != null || !saved && requestJob?.isActive == true ||
                replacementInvite != null) return@launch
            if (runCatching { PairingInvite.parse(value) }.isSuccess) replacementInvite = value
        }
    }

    fun cancelReplacement() { replacementInvite = null }

    fun confirmReplacement() {
        val invitation = replacementInvite ?: return
        if (submittingAction != null) return
        if (runCatching { PairingInvite.parse(invitation) }.isFailure) {
            replacementInvite = null
            status = LinkStatus.INVALID
            return
        }
        if (!saved) {
            replacementInvite = null
            edit(invitation)
            connect()
            return
        }
        requestJob?.cancel()
        requestJob = viewModelScope.launch {
            initialized.await()
            try {
                operations.withLock {
                    withContext(Dispatchers.IO) { identity.forget() }
                    active = null; saved = false; snapshot = null; code = ""; outgoing = null
                    commandStatus = null
                    notificationRequestId = null
                    hasGuardianPairing = false
                    remoteAvailable = false; remoteEnabled = false; decisionStatus = DecisionStatus.IDLE
                    input = invitation; status = LinkStatus.IDLE; replacementInvite = null
                }
                requestJob = null
                connect()
            } catch (ex: CancellationException) { throw ex }
            catch (_: Exception) { status = LinkStatus.OFFLINE }
        }
    }

    var localCodeAttempt by mutableStateOf(false); private set

    fun connect() {
        val invite = runCatching { PairingInvite.parse(input) }.getOrNull()
        if (invite == null) { status = LinkStatus.INVALID; return }
        startPairing { invite to null }
    }

    fun connectWithLocalCode(value: String) {
        if (!value.matches(Regex("[0-9]{6}")) || saved || refreshing || requestJob?.isActive == true) return
        startPairing(localCode = true) {
            val candidates = LocalPairingDiscovery.find()
            for (target in candidates) {
                val invite = PairingInvite(target, value, System.currentTimeMillis() / 1000 + 120)
                try {
                    return@startPairing invite to client.pair(invite)
                } catch (_: java.io.IOException) { }
            }
            throw java.io.IOException("No matching local pairing code")
        }
    }

    private fun startPairing(localCode: Boolean = false, lookup: () -> Pair<PairingInvite, String?>) {
        if (saved || requestJob?.isActive == true) return
        localCodeAttempt = localCode
        requestJob = viewModelScope.launch {
            initialized.await()
            operations.withLock {
                refreshing = true
                status = LinkStatus.CONNECTING
                pairingIssue = null
                pairingAddress = ""
                try {
                    val (invite, comparisonCode) = withContext(Dispatchers.IO) { lookup() }
                    pairingAddress = invite.relay?.origin ?: invite.connection.origin
                    if (invite.relay != null) {
                        status = LinkStatus.WAITING
                        var last: Exception? = null
                        while (System.currentTimeMillis() / 1000 < invite.expires) {
                            try {
                                val received = withContext(Dispatchers.IO) {
                                    var sequence: Long? = null
                                    val snapshot = readRelay(invite.relay, 0) { sequence = it }
                                    identity.saveRemote(invite.relay)
                                    sequence?.let(identity::acceptRemoteSequence)
                                    snapshot
                                }
                                active = null
                                accept(received)
                                saved = true
                                input = ""
                                // Announce paired phone to PC relay so PC marks phone as paired and clears QR
                                withContext(Dispatchers.IO) {
                                    runCatching {
                                        val deviceName = android.os.Build.MODEL ?: "Android"
                                        val pairDecision = RelayClient.prepareDevicePairDecision(invite.relay, deviceName)
                                        RelayClient.sendPreparedDecision(invite.relay, pairDecision)
                                    }
                                }
                                return@withLock
                            } catch (ex: DesktopRejected) {
                                throw ex
                            } catch (ex: java.io.IOException) {
                                last = ex
                                delay(2000)
                            }
                        }
                        throw last ?: java.io.IOException("Relay invitation expired")
                    }
                    code = withContext(Dispatchers.IO) {
                        val comparison = comparisonCode ?: client.pair(invite)
                        identity.save(invite.connection)
                        comparison
                    }
                    active = invite.connection
                    saved = true
                    status = LinkStatus.WAITING
                    while (System.currentTimeMillis() / 1000 < invite.expires) {
                        delay(2000)
                        val received = withContext(Dispatchers.IO) { fetchSnapshot(invite.connection) }
                        if (received != null) { accept(received); input = ""; return@withLock }
                    }
                    reject()
                } catch (ex: CancellationException) { throw ex }
                catch (ex: DesktopRejected) { pairingIssue = pairingFailure(ex); reject() }
                catch (ex: Exception) { pairingIssue = pairingFailure(ex); status = LinkStatus.OFFLINE }
                finally { refreshing = false }
            }
        }
    }

    fun refresh() {
        if (refreshing || decisionStatus == DecisionStatus.SENDING || requestJob?.isActive == true) return
        requestJob = viewModelScope.launch { initialized.await(); refreshOnce() }
    }

    fun openTimeRequest(room: String, requestId: String) {
        if (requestId.isBlank() || requestId.length > 128) return
        viewModelScope.launch {
            initialized.await()
            operations.withLock {
                if (withContext(Dispatchers.IO) { identity.remote()?.room } != room) return@launch
                notificationRequestId = requestId
            }
            refresh()
        }
    }

    fun dismissTimeRequestNotification() {
        notificationRequestId = null
    }

    private suspend fun refreshOnce() = operations.withLock {
        val peer = active
        val relay = withContext(Dispatchers.IO) { identity.remote() }
        if (peer == null && relay == null) return@withLock
        refreshing = true
        try {
            expirePendingDecision()
            val received = withContext(Dispatchers.IO) { fetchSnapshot(peer, relay) }
            if (received == null) {
                status = LinkStatus.WAITING
                code = withContext(Dispatchers.IO) {
                    MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(identity.publicKey))
                        .joinToString("") { "%02X".format(it) }.take(12)
                }
            } else accept(received)
        } catch (ex: CancellationException) { throw ex }
        catch (_: DesktopRejected) { reject() }
        catch (_: Exception) {
            status = LinkStatus.OFFLINE
        }
        finally { refreshing = false }
    }

    private suspend fun accept(received: DesktopSnapshot) {
        val pending = outgoing
        val request = received.timeRequest
        if (pending != null) {
            val receipt = received.policyReceipt?.takeIf(pending::matches)
            val deliveredFocus = pending.isFocusHandoff && received.focusTransfer?.let {
                it.decisionId == pending.id && pending.action == "focus-to-${it.destination}"
            } == true
            val statusFromPc = when (receipt?.state) {
                "Applying" -> CommandStatus.APPLYING
                "Applied" -> if (pending.isTimeDecision || pending.isFocusHandoff)
                    CommandStatus.APPLYING else CommandStatus.APPLIED
                "Failed" -> CommandStatus.PC_RETRYING
                "Expired" -> CommandStatus.EXPIRED
                else -> null
            }
            val timeResult = request?.takeIf { pending.isTimeDecision && it.id == pending.requestId }?.let {
                when (it.status) {
                    "ApprovedAwaitingDevice", "Applying" -> CommandStatus.APPLYING
                    "Applied" -> if (pending.approve) CommandStatus.APPLIED else CommandStatus.UNCONFIRMED
                    "Rejected" -> if (pending.approve) CommandStatus.UNCONFIRMED else CommandStatus.APPLIED
                    "Expired" -> CommandStatus.EXPIRED
                    else -> null
                }
            }
            (timeResult ?: statusFromPc)?.let {
                if (!pending.isExpired(java.time.Instant.now()) || !pending.isFocusHandoff)
                    commandStatus = it
            }
            when {
                deliveredFocus -> commandStatus = CommandStatus.APPLYING
                timeResult != null && timeResult != CommandStatus.APPLYING -> clearPendingDecision()
                statusFromPc == CommandStatus.EXPIRED && !pending.isFocusHandoff -> clearPendingDecision()
                statusFromPc == CommandStatus.APPLIED -> {
                    planSaved = pending.action == "update-plan"
                    clearPendingDecision()
                }
            }
        }
        snapshot = displayTimeDecision(received)
        withContext(Dispatchers.IO) { identity.cache(received) }
        readRemoteState()
        code = ""
        status = LinkStatus.CONNECTED
        pairingIssue = null
    }

    private fun displayTimeDecision(received: DesktopSnapshot): DesktopSnapshot {
        val request = received.timeRequest
        val timeDecision = outgoing?.takeIf { it.isTimeDecision && it.requestId == request?.id }
        decisionStatus = when {
            timeDecision == null -> DecisionStatus.IDLE
            timeDecision.sent -> DecisionStatus.SENT
            else -> DecisionStatus.FAILED
        }
        return if (request != null && request.isPending() && timeDecision?.sent == true) {
            received.copy(timeRequest = request.copy(
                status = if (timeDecision.approve) "ApprovalSent" else "RejectionSent",
                grantedMinutes = timeDecision.minutes))
        } else received
    }

    private suspend fun expirePendingDecision() {
        val pending = outgoing ?: return
        if (!pending.isExpired(java.time.Instant.now())) return
        if (pending.isFocusHandoff) {
            commandStatus = CommandStatus.UNCONFIRMED
            return
        }
        clearPendingDecision()
        commandStatus = CommandStatus.UNCONFIRMED
        decisionStatus = DecisionStatus.IDLE
        if (pending.isTimeDecision) {
            val cached = withContext(Dispatchers.IO) { identity.cached() }
            if (cached?.timeRequest?.id == pending.requestId) snapshot = displayTimeDecision(cached.copy(stale = true))
        }
    }

    private suspend fun clearPendingDecision() {
        withContext(Dispatchers.IO) { identity.saveDecision(null) }
        outgoing = null
    }

    private suspend fun readRemoteState() {
        val remote = withContext(Dispatchers.IO) { identity.remote() }
        hasGuardianPairing = remote?.guardianKey != null
        remoteEnabled = remote != null
        remoteAvailable = remote?.decisionToken?.isNotBlank() == true
    }

    private suspend fun reject() {
        snapshot = null
        outgoing = null
        commandStatus = null
        notificationRequestId = null
        decisionStatus = DecisionStatus.IDLE
        hasGuardianPairing = false
        remoteAvailable = false
        status = LinkStatus.REJECTED
        withContext(Dispatchers.IO) {
            identity.cache(null)
            identity.saveDecision(null)
            identity.saveRemote(null)
        }
        remoteEnabled = false
    }

    fun forget() {
        requestJob?.cancel()
        requestJob = viewModelScope.launch {
            operations.withLock {
                try {
                    withContext(Dispatchers.IO) { identity.forget() }
                    active = null; saved = false; snapshot = null; code = ""; input = ""; outgoing = null
                    commandStatus = null
                    notificationRequestId = null
                    status = LinkStatus.IDLE; decisionStatus = DecisionStatus.IDLE; replacementInvite = null
                    pairingIssue = null; pairingAddress = ""
                    hasGuardianPairing = false
                    remoteAvailable = false; remoteEnabled = false
                } catch (ex: CancellationException) { throw ex }
                catch (_: Exception) { status = LinkStatus.OFFLINE }
            }
        }
    }

    fun decide(request: TimeRequest, approve: Boolean, minutes: Int? = null, guardianPin: String? = null) {
        if (!request.isPending() || snapshot?.timeRequest?.id != request.id) return
        if (snapshot?.guardianSessionAuthorized == true && guardianPin == null) return
        val retry = outgoing?.takeIf { it.isTimeDecision && it.requestId == request.id && !it.sent }
        if (retry == null && approve && (minutes == null || minutes !in 1..180)) return
        submitDecision(if (approve) "approve" else "reject", retry) { remote ->
            check(request.isPending()) { "Request expired" }
            RelayClient.prepareDecision(remote, request.id, approve, minutes, guardianPin)
        }
    }


    fun submitPlan(schedule: List<PlanDay>, guardianPin: String? = null) {
        if (schedule.size != 7 || !canSubmitCommand) return
        planSaved = false
        submitDecision("update-plan") { RelayClient.preparePlanDecision(it, schedule, guardianPin) }
    }

    fun submitSessionAction(command: String, guardianPin: String? = null) {
        if (command !in listOf("lock", "pause", "resume")) return
        if (snapshot?.guardianSessionAuthorized == true && guardianPin == null) return
        submitDecision("session-action") { RelayClient.prepareSessionActionDecision(it, command, guardianPin) }
    }

    fun transferFocusFromDesktop() {
        val id = snapshot?.activeDesktopFocusId ?: return
        if (snapshot?.mode != "Personal") return
        submitDecision("focus-to-phone") { RelayClient.prepareFocusHandoff(it, id) }
    }

    fun transferFocusToDesktop(focusId: String, goalSeconds: Long, elapsedSeconds: Long, intention: String) {
        if (!canSendFocusToDesktop) return
        submitDecision("focus-to-desktop") { RelayClient.prepareFocusHandoff(it, focusId, goalSeconds, elapsedSeconds, intention) }
    }

    fun acknowledgeFocusTransfer(id: String) {
        viewModelScope.launch {
            operations.withLock {
                if (pendingFocusTransfer?.decisionId != id) return@withLock
                clearPendingDecision()
                commandStatus = CommandStatus.APPLIED
            }
        }
    }

    fun abandonExpiredFocusTransfer() {
        viewModelScope.launch {
            operations.withLock {
                val pending = outgoing ?: return@withLock
                if (pending.isFocusHandoff && pending.isExpired(java.time.Instant.now())) clearPendingDecision()
            }
        }
    }

    fun renewFamilyWeek(totalMinutes: Int, phoneMinutes: Int, pin: String) {
        if (!canSubmitCommand || snapshot?.mode != "Family" || !hasGuardianPairing ||
            snapshot?.guardianSessionAuthorized != true || totalMinutes !in 1..1440 || phoneMinutes !in 1..totalMinutes) return
        submitDecision("renew-family-week") { RelayClient.prepareFamilyWeek(it, totalMinutes, phoneMinutes, pin) }
    }

    fun cancelPendingChange(changeId: String) {
        if (!canSubmitCommand || snapshot?.mode != "Personal" || snapshot?.pendingChange?.id != changeId) return
        submitDecision("cancel-pending-change") { RelayClient.prepareCancelPending(it, changeId) }
    }

    fun submitAppRule(appName: String, mode: String, dailyLimitMinutes: Int, guardianPin: String? = null) {
        if (appName.isBlank()) return
        submitDecision("update-app-rule") { RelayClient.prepareAppRuleDecision(it, appName, mode, dailyLimitMinutes, guardianPin) }
    }

    fun submitAppRules(appNames: List<String>, mode: String, dailyLimitMinutes: Int, guardianPin: String? = null) {
        if (!canSubmitCommand || snapshot?.appRuleBatchSupported != true || appNames.size !in 2..MAX_BATCH_APP_RULES) return
        submitDecision("update-app-rules") {
            RelayClient.prepareAppRulesDecision(it, appNames, mode, dailyLimitMinutes, guardianPin)
        }
    }

    fun submitTemporaryAllowance(allowance: TemporaryAllowance, remove: Boolean, guardianPin: String) {
        if (snapshot?.temporaryAllowanceSupported != true || snapshot?.mode != "Family") return
        val action = if (remove) "remove-temporary-allowance" else "add-temporary-allowance"
        submitDecision(action) { RelayClient.prepareTemporaryAllowance(it, allowance, remove, guardianPin) }
    }

    fun submitWebGuard(
        webGuardEnabled: Boolean? = null,
        safeSearchEnforced: Boolean? = null,
        blockedWebDomains: List<String>? = null,
        action: String? = null,
        domain: String? = null,
        guardianPin: String? = null,
        blockShortFormVideo: Boolean? = null
    ) {
        submitDecision("update-web-guard") {
            RelayClient.prepareWebGuardDecision(it, webGuardEnabled, safeSearchEnforced, blockedWebDomains, action, domain, guardianPin, blockShortFormVideo)
        }
    }

    private fun submitDecision(action: String, retry: PendingDecision? = null, prepare: (RelaySettings) -> PendingDecision) {
        if (!remoteReady || submittingAction != null || retry != outgoing) return
        val isTimeDecision = action == "approve" || action == "reject"
        if (snapshot?.timeApprover == true && (!isTimeDecision || snapshot?.roleEnrolled != true)) return
        val previousStatus = commandStatus
        submittingAction = action
        commandStatus = CommandStatus.SENDING
        if (isTimeDecision) decisionStatus = DecisionStatus.SENDING
        viewModelScope.launch {
            operations.withLock {
                try {
                    // A refresh may have resolved a pending request while this coroutine waited.
                    if (!remoteReady || retry != outgoing) {
                        if (commandStatus == CommandStatus.SENDING) commandStatus = previousStatus
                        if (isTimeDecision) snapshot?.let(::displayTimeDecision)
                        return@withLock
                    }
                    val remote = withContext(Dispatchers.IO) { identity.remote() ?: error("Remote access unavailable") }
                    val prepared = withContext(Dispatchers.IO) {
                        val decision = retry ?: prepare(remote)
                        check(decision.room == remote.room && !decision.isExpired(java.time.Instant.now()))
                        identity.saveDecision(decision)
                        decision
                    }
                    outgoing = prepared
                    withContext(Dispatchers.IO) { sendRelay(remote, prepared) }
                    val sent = prepared.copy(sent = true)
                    withContext(Dispatchers.IO) { identity.saveDecision(sent) }
                    outgoing = sent
                    commandStatus = CommandStatus.SENT
                    if (isTimeDecision) {
                        snapshot = snapshot?.let(::displayTimeDecision)
                    }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (_: DesktopRejected) {
                    reject()
                } catch (_: Exception) {
                    commandStatus = if (outgoing == null) CommandStatus.FAILED else CommandStatus.AWAITING_CONFIRMATION
                    if (isTimeDecision) decisionStatus = DecisionStatus.FAILED
                } finally {
                    submittingAction = null
                }
            }
        }
    }

    private fun fetchSnapshot(connection: DesktopConnection?, relay: RelaySettings? = null): DesktopSnapshot? {
        fun read(settings: RelaySettings) = readRelay(settings, identity.remoteSequence()) {
            identity.acceptRemoteSequence(settings.room, it)
        }
        val result = try { if (relay != null) read(relay)
            else client.snapshot(requireNotNull(connection)) }
        catch (ex: DesktopRejected) { throw ex }
        catch (ex: java.io.IOException) {
            val remote = identity.remote() ?: throw ex
            read(remote)
        }
        result?.remoteDecisionToken?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }?.let { token ->
            identity.remote()?.let { if (it.decisionToken != token) identity.saveRemote(it.copy(decisionToken = token)) }
        }
        return result
    }
}
