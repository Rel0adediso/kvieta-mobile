package com.kvieta.companion.connection

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection

internal const val MAX_BATCH_APP_RULES = 16

data class RelaySettings(val origin: String, val room: String, val readToken: String, val key: String,
                         val decisionToken: String = "", val guardianKey: String? = null) {
    init {
        require(origin == ORIGIN)
        require(room.matches(Regex("[a-f0-9]{64}")) && readToken.matches(Regex("[a-f0-9]{64}")))
        require(decisionToken.isEmpty() || decisionToken.matches(Regex("[a-f0-9]{64}")))
        require(Base64.getDecoder().decode(key).size == 32)
        require(guardianKey == null || guardianKey.length in 1..512)
    }
    fun json(): JSONObject = JSONObject().put("origin", origin).put("room", room).put("readToken", readToken)
        .put("key", key).put("decisionToken", decisionToken).put("guardianKey", guardianKey ?: JSONObject.NULL)
    companion object {
        const val ORIGIN = "https://kvieta-companion-relay.ygz-gur39.workers.dev"
        fun parse(data: JSONObject) = RelaySettings(data.getString("origin"), data.getString("room"), data.getString("readToken"),
            data.getString("key"), data.optionalText("decisionToken") ?: "", data.optionalText("guardianKey"))
    }
}

object RelayClient {
    fun snapshot(settings: RelaySettings, minimumSequence: Long, acceptSequence: (Long) -> Unit): DesktopSnapshot =
        decrypt(settings, readEnvelope(settings), minimumSequence, acceptSequence)

    internal fun readFamilyPlan(settings: RelaySettings): String =
        decode(settings, readEnvelope(settings), 0) { data, _, _ -> data.getString("familyPlan") }

    private fun readEnvelope(settings: RelaySettings): JSONObject {
        val connection = URL(settings.origin + "/v1/rooms/" + settings.room).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Authorization", "Bearer " + settings.readToken)
            if (connection.responseCode == 410) throw DesktopRejected()
            if (connection.responseCode != 200) throw IOException("Remote summary unavailable")
            val bytes = connection.inputStream.use { it.readBytesLimited(262144) }
            return JSONObject(bytes.toString(Charsets.UTF_8))
        } finally { connection.disconnect() }
    }

    fun sendDecision(settings: RelaySettings, requestId: String, approve: Boolean, grantedMinutes: Int?): String {
        val decision = prepareDecision(settings, requestId, approve, grantedMinutes)
        sendPreparedDecision(settings, decision)
        return decision.id
    }

    fun prepareDecision(settings: RelaySettings, requestId: String, approve: Boolean, grantedMinutes: Int?,
                        guardianPin: String? = null): PendingDecision {
        require(settings.decisionToken.matches(Regex("[a-f0-9]{64}")))
        require(requestId.matches(Regex("[0-9a-fA-F-]{36}")))
        require(!approve || grantedMinutes != null && grantedMinutes in 1..180)
        val decidedAt = java.time.Instant.now()
        val sequence = decidedAt.toEpochMilli()
        val decisionId = java.util.UUID.randomUUID().toString()
        val payload = JSONObject().put("sequence", sequence).put("decisionId", decisionId).put("requestId", requestId)
            .put("action", if (approve) "approve" else "reject")
            .put("grantedMinutes", if (approve) grantedMinutes else JSONObject.NULL)
            .put("decidedAtUtc", decidedAt.toString())
        attachGuardianProof(settings, payload, guardianPin)
        val box = encryptDecision(settings, payload.toString().toByteArray(Charsets.UTF_8))
        return PendingDecision(decisionId, requestId, approve, grantedMinutes, sequence, box, settings.room)
    }

    fun preparePlanDecision(settings: RelaySettings, schedule: List<PlanDay>, guardianPin: String? = null): PendingDecision {
        require(schedule.size == 7)
        val decisionId = java.util.UUID.randomUUID().toString()
        val decidedAt = java.time.Instant.now()
        val sequence = decidedAt.toEpochMilli()
        val payloadJson = JSONObject().put("deviceId", "android").put("schedule", org.json.JSONArray().apply {
            schedule.forEach { day -> put(JSONObject().put("day", day.day).put("isEnabled", day.enabled)
                .put("allowedFrom", day.from).put("allowedUntil", day.until).put("dailyLimitMinutes", day.dailyLimitMinutes)) }
        }).toString()
        val payload = JSONObject().put("sequence", sequence).put("decisionId", decisionId).put("requestId", decisionId)
            .put("action", "update-plan").put("grantedMinutes", JSONObject.NULL).put("decidedAtUtc", decidedAt.toString())
            .put("payloadJson", payloadJson)
        attachGuardianProof(settings, payload, guardianPin)
        val box = encryptDecision(settings, payload.toString().toByteArray(Charsets.UTF_8))
        return PendingDecision(decisionId, decisionId, false, null, sequence, box, settings.room, action = "update-plan", payloadJson = payloadJson)
    }

    fun prepareSessionActionDecision(settings: RelaySettings, command: String, guardianPin: String? = null): PendingDecision {
        require(settings.decisionToken.matches(Regex("[a-f0-9]{64}")))
        require(command in listOf("lock", "pause", "resume"))
        val decisionId = java.util.UUID.randomUUID().toString()
        val decidedAt = java.time.Instant.now()
        val sequence = decidedAt.toEpochMilli()
        val payloadJson = JSONObject().put("command", command).toString()
        val payload = JSONObject().put("sequence", sequence).put("decisionId", decisionId).put("requestId", decisionId)
            .put("action", "session-action").put("grantedMinutes", JSONObject.NULL).put("decidedAtUtc", decidedAt.toString())
            .put("payloadJson", payloadJson)
        attachGuardianProof(settings, payload, guardianPin)
        val box = encryptDecision(settings, payload.toString().toByteArray(Charsets.UTF_8))
        return PendingDecision(decisionId, decisionId, false, null, sequence, box, settings.room, action = "session-action", payloadJson = payloadJson)
    }

    fun prepareAppRuleDecision(settings: RelaySettings, appName: String, mode: String, dailyLimitMinutes: Int,
                               guardianPin: String? = null): PendingDecision =
        prepareRuleDecision(settings, "update-app-rule", JSONObject().put("name", appName.trim().also {
            require(it.isNotBlank())
        }), mode, dailyLimitMinutes, guardianPin)

    fun prepareAppRulesDecision(settings: RelaySettings, appNames: List<String>, mode: String, dailyLimitMinutes: Int,
                                guardianPin: String? = null): PendingDecision {
        require(appNames.size in 2..MAX_BATCH_APP_RULES && appNames.all { it.isNotBlank() })
        val body = JSONObject().put("names", JSONArray(appNames.map(String::trim)))
        return prepareRuleDecision(settings, "update-app-rules", body, mode, dailyLimitMinutes, guardianPin)
    }

    private fun prepareRuleDecision(settings: RelaySettings, action: String, body: JSONObject, mode: String,
                                    dailyLimitMinutes: Int, guardianPin: String?): PendingDecision {
        require(settings.decisionToken.matches(Regex("[a-f0-9]{64}")))
        require(mode in listOf("Blocked", "Limited", "ScheduleOnly", "FocusBlocked", "Unlimited"))
        val decisionId = java.util.UUID.randomUUID().toString()
        val decidedAt = java.time.Instant.now()
        val sequence = decidedAt.toEpochMilli()
        val payloadJson = body.put("mode", mode)
            .put("dailyLimitMinutes", dailyLimitMinutes.coerceIn(0, 1440))
            .toString()
        val payload = JSONObject().put("sequence", sequence).put("decisionId", decisionId).put("requestId", decisionId)
            .put("action", action).put("grantedMinutes", JSONObject.NULL).put("decidedAtUtc", decidedAt.toString())
            .put("payloadJson", payloadJson)
        attachGuardianProof(settings, payload, guardianPin)
        val box = encryptDecision(settings, payload.toString().toByteArray(Charsets.UTF_8))
        return PendingDecision(decisionId, decisionId, false, null, sequence, box, settings.room, action = action, payloadJson = payloadJson)
    }

    fun prepareFamilyWeek(settings: RelaySettings, totalMinutes: Int, phoneMinutes: Int, guardianPin: String): PendingDecision {
        require(settings.decisionToken.matches(Regex("[a-f0-9]{64}")) && settings.guardianKey != null)
        require(totalMinutes in 1..1440 && phoneMinutes in 1..totalMinutes)
        val decidedAt = java.time.Instant.now()
        val sequence = decidedAt.toEpochMilli()
        val decisionId = java.util.UUID.randomUUID().toString()
        val action = "renew-family-week"
        val body = JSONObject().put("totalMinutes", totalMinutes).put("phoneMinutes", phoneMinutes).toString()
        val payload = JSONObject().put("sequence", sequence).put("decisionId", decisionId).put("requestId", decisionId)
            .put("action", action).put("grantedMinutes", JSONObject.NULL).put("decidedAtUtc", decidedAt.toString())
            .put("payloadJson", body)
        attachGuardianProof(settings, payload, guardianPin)
        val box = encryptDecision(settings, payload.toString().toByteArray(Charsets.UTF_8))
        return PendingDecision(decisionId, decisionId, false, null, sequence, box, settings.room, action = action, payloadJson = body)
    }

    fun prepareCancelPending(settings: RelaySettings, changeId: String): PendingDecision {
        require(settings.decisionToken.matches(Regex("[a-f0-9]{64}")))
        require(java.util.UUID.fromString(changeId).toString().equals(changeId, ignoreCase = true))
        val decidedAt = java.time.Instant.now()
        val sequence = decidedAt.toEpochMilli()
        val decisionId = java.util.UUID.randomUUID().toString()
        val action = "cancel-pending-change"
        val payload = JSONObject().put("sequence", sequence).put("decisionId", decisionId).put("requestId", decisionId)
            .put("action", action).put("grantedMinutes", JSONObject.NULL).put("decidedAtUtc", decidedAt.toString())
            .put("payloadJson", changeId)
        val box = encryptDecision(settings, payload.toString().toByteArray(Charsets.UTF_8))
        return PendingDecision(decisionId, decisionId, false, null, sequence, box, settings.room, action = action, payloadJson = changeId)
    }

    fun prepareFocusHandoff(settings: RelaySettings, focusId: String, goalSeconds: Long? = null,
                            elapsedSeconds: Long? = null, intention: String? = null): PendingDecision {
        require(focusId == java.util.UUID.fromString(focusId).toString())
        val id = java.util.UUID.randomUUID().toString()
        val decidedAt = java.time.Instant.now()
        val sequence = decidedAt.toEpochMilli()
        val body = JSONObject().put("focusId", focusId).put("goalSeconds", goalSeconds)
            .put("elapsedSeconds", elapsedSeconds).put("intention", intention).toString()
        val action = if (goalSeconds == null) "focus-to-phone" else "focus-to-desktop"
        val payload = JSONObject().put("sequence", sequence).put("decisionId", id).put("requestId", id)
            .put("action", action).put("grantedMinutes", JSONObject.NULL).put("decidedAtUtc", decidedAt.toString())
            .put("payloadJson", body)
        return PendingDecision(id, id, false, null, sequence,
            encryptDecision(settings, payload.toString().toByteArray(Charsets.UTF_8)), settings.room, action = action)
    }

    fun prepareTemporaryAllowance(settings: RelaySettings, allowance: TemporaryAllowance, remove: Boolean,
                                  guardianPin: String): PendingDecision {
        require(settings.guardianKey != null && settings.decisionToken.isNotBlank())
        val id = java.util.UUID.randomUUID().toString()
        val decidedAt = java.time.Instant.now()
        val sequence = decidedAt.toEpochMilli()
        val action = if (remove) "remove-temporary-allowance" else "add-temporary-allowance"
        val body = if (remove) JSONObject().put("id", allowance.id) else allowance.json()
        val payload = JSONObject().put("sequence", sequence).put("decisionId", id).put("requestId", id)
            .put("action", action).put("grantedMinutes", JSONObject.NULL).put("decidedAtUtc", decidedAt.toString())
            .put("payloadJson", body.toString())
        attachGuardianProof(settings, payload, guardianPin)
        return PendingDecision(id, id, false, null, sequence,
            encryptDecision(settings, payload.toString().toByteArray(Charsets.UTF_8)), settings.room, action = action)
    }

    fun prepareDevicePairDecision(settings: RelaySettings, deviceName: String): PendingDecision {
        require(settings.decisionToken.matches(Regex("[a-f0-9]{64}")))
        val decisionId = java.util.UUID.randomUUID().toString()
        val decidedAt = java.time.Instant.now()
        val sequence = decidedAt.toEpochMilli()
        val payloadJson = JSONObject().put("deviceName", deviceName.take(64)).toString()
        val payload = JSONObject().put("sequence", sequence).put("decisionId", decisionId).put("requestId", decisionId)
            .put("action", "pair-device").put("grantedMinutes", JSONObject.NULL).put("decidedAtUtc", decidedAt.toString())
            .put("payloadJson", payloadJson)
        val box = encryptDecision(settings, payload.toString().toByteArray(Charsets.UTF_8))
        return PendingDecision(decisionId, decisionId, false, null, sequence, box, settings.room, action = "pair-device", payloadJson = payloadJson)
    }

    fun prepareWebGuardDecision(
        settings: RelaySettings,
        webGuardEnabled: Boolean? = null,
        safeSearchEnforced: Boolean? = null,
        blockedWebDomains: List<String>? = null,
        action: String? = null,
        domain: String? = null,
        guardianPin: String? = null,
        blockShortFormVideo: Boolean? = null
    ): PendingDecision {
        require(settings.decisionToken.matches(Regex("[a-f0-9]{64}")))
        val decisionId = java.util.UUID.randomUUID().toString()
        val decidedAt = java.time.Instant.now()
        val sequence = decidedAt.toEpochMilli()
        val payloadObj = JSONObject()
        webGuardEnabled?.let { payloadObj.put("webGuardEnabled", it) }
        blockShortFormVideo?.let { payloadObj.put("blockShortFormVideo", it) }
        safeSearchEnforced?.let { payloadObj.put("safeSearchEnforced", it) }
        blockedWebDomains?.let { domains ->
            val arr = org.json.JSONArray()
            domains.forEach { arr.put(it) }
            payloadObj.put("blockedWebDomains", arr)
        }
        action?.let { payloadObj.put("action", it) }
        domain?.let { payloadObj.put("domain", it) }
        val payloadJson = payloadObj.toString()
        val payload = JSONObject().put("sequence", sequence).put("decisionId", decisionId).put("requestId", decisionId)
            .put("action", "update-web-guard").put("grantedMinutes", JSONObject.NULL).put("decidedAtUtc", decidedAt.toString())
            .put("payloadJson", payloadJson)
        attachGuardianProof(settings, payload, guardianPin)
        val box = encryptDecision(settings, payload.toString().toByteArray(Charsets.UTF_8))
        return PendingDecision(decisionId, decisionId, false, null, sequence, box, settings.room, action = "update-web-guard", payloadJson = payloadJson)
    }

    private fun attachGuardianProof(settings: RelaySettings, payload: JSONObject, pin: String?) {
        if (pin == null) return
        require(pin.matches(Regex("[0-9]{4,8}")))
        val key = KeyFactory.getInstance("RSA").generatePublic(
            X509EncodedKeySpec(Base64.getDecoder().decode(requireNotNull(settings.guardianKey)))
        )
        val content = listOf(
            "kvieta-parent-policy-v2", settings.room, payload.getLong("sequence").toString(),
            payload.getString("decisionId"), payload.getString("requestId"), payload.getString("action"),
            if (payload.isNull("grantedMinutes")) "" else payload.getInt("grantedMinutes").toString(),
            java.time.Instant.parse(payload.getString("decidedAtUtc")).toEpochMilli().toString(),
            Base64.getEncoder().encodeToString((payload.optionalText("payloadJson") ?: "").toByteArray(Charsets.UTF_8))
        ).joinToString("\n")
        val digest = MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
        val plaintext = digest + pin.toByteArray(Charsets.US_ASCII)
        try {
            val cipher = Cipher.getInstance("RSA/ECB/OAEPPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, OAEPParameterSpec(
                "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT
            ))
            payload.put("parentProof", Base64.getEncoder().encodeToString(cipher.doFinal(plaintext)))
        } finally { plaintext.fill(0) }
    }

    fun sendPreparedDecision(settings: RelaySettings, decision: PendingDecision) {
        require(decision.room == settings.room)
        val connection = URL(settings.origin + "/v1/rooms/" + settings.room + "/decision").openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 8000; connection.readTimeout = 8000; connection.instanceFollowRedirects = false
            connection.requestMethod = "PUT"; connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer " + settings.decisionToken)
            connection.setRequestProperty("Content-Type", "application/json")
            val bytes = JSONObject().put("sequence", decision.sequence).put("box", decision.box).toString().toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(bytes.size); connection.outputStream.use { it.write(bytes) }
            if (connection.responseCode == 410) throw DesktopRejected()
            if (connection.responseCode != 200) throw IOException("Decision could not be delivered: HTTP ${connection.responseCode}")
        } finally { connection.disconnect() }
    }

    fun registerFcmToken(settings: RelaySettings, fcmToken: String): Boolean {
        val connection = URL(settings.origin + "/v1/rooms/" + settings.room + "/fcm").openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 8000; connection.readTimeout = 8000; connection.instanceFollowRedirects = false
            connection.requestMethod = "POST"; connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer " + settings.readToken)
            connection.setRequestProperty("Content-Type", "application/json")
            val bytes = JSONObject().put("token", fcmToken).toString().toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            return connection.responseCode == 200
        } catch (_: IOException) {
            return false
        } finally { connection.disconnect() }
    }

    private fun encryptDecision(settings: RelaySettings, plain: ByteArray): String {
        val keyBytes = Base64.getDecoder().decode(settings.key)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"))
            cipher.updateAAD(("kvieta-relay-decision-v1\n" + settings.room).toByteArray(Charsets.UTF_8))
            return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(plain))
        } finally { keyBytes.fill(0); plain.fill(0) }
    }

    fun decrypt(settings: RelaySettings, envelope: JSONObject, minimumSequence: Long, acceptSequence: (Long) -> Unit): DesktopSnapshot =
        decode(settings, envelope, minimumSequence) { data, sequence, published ->
            val snapshot = DesktopClient.parseSnapshot(data)
            acceptSequence(sequence)
            snapshot.copy(viaRelay = true, stale = snapshot.stale || published.isBefore(java.time.Instant.now().minusSeconds(180)))
        }

    private fun <T> decode(settings: RelaySettings, envelope: JSONObject, minimumSequence: Long,
                           read: (JSONObject, Long, java.time.Instant) -> T): T {
        val packed = Base64.getDecoder().decode(envelope.getString("box"))
        require(packed.size in 29..65536)
        val keyBytes = Base64.getDecoder().decode(settings.key)
        val plain = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, packed, 0, 12))
            cipher.updateAAD(("kvieta-relay-v1\n" + settings.room).toByteArray(Charsets.UTF_8))
            cipher.doFinal(packed, 12, packed.size - 12)
        } finally { keyBytes.fill(0) }
        try {
            val payload = JSONObject(plain.toString(Charsets.UTF_8))
            val sequence = payload.getLong("sequence")
            require(sequence > 0 && sequence >= minimumSequence && sequence == envelope.getLong("sequence"))
            val published = java.time.Instant.parse(payload.getString("publishedAtUtc"))
            require(!published.isAfter(java.time.Instant.now().plusSeconds(90)))
            return read(payload.getJSONObject("snapshot"), sequence, published)
        } finally { plain.fill(0) }
    }
}
