package com.kvieta.companion.connection

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.UnrecoverableKeyException
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import javax.crypto.AEADBadTagException
import org.json.JSONException

interface SigningIdentity {
    fun ensure()
    val deviceId: String
    val publicKey: String
    fun sign(content: String): String
}

interface CompanionIdentity : SigningIdentity {
    fun connection(): DesktopConnection?
    fun save(connection: DesktopConnection)
    fun forget()
    fun remote(): RelaySettings?
    fun saveRemote(value: RelaySettings?)
    fun remoteSequence(): Long
    fun acceptRemoteSequence(value: Long)
    fun acceptRemoteSequence(room: String, value: Long) {
        check(remote()?.room == room) { "The connection changed during refresh" }
        acceptRemoteSequence(value)
    }
    fun cache(value: DesktopSnapshot?)
    fun cached(): DesktopSnapshot?
    fun pendingDecision(): PendingDecision?
    fun saveDecision(value: PendingDecision?)
    fun isBiometricEnabled(): Boolean = true
    fun setBiometricEnabled(enabled: Boolean) {}
}

class DeviceIdentity(private val context: Context, private val profile: String = ConnectionProfiles.PRIMARY) : CompanionIdentity {
    companion object { private val sequenceLock = Any() }
    private val suffix = profile.takeIf { it.isNotEmpty() }?.let { "-$it" }.orEmpty()
    private val preferences = context.getSharedPreferences("desktop-connection$suffix", Context.MODE_PRIVATE)
    private val alias = "kvieta-dashboard-device-v1$suffix"
    private val relayAlias = "kvieta-dashboard-relay-wrap-v1$suffix"
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    override fun isBiometricEnabled(): Boolean = preferences.getBoolean("biometricEnabled", true)
    override fun setBiometricEnabled(enabled: Boolean) {
        preferences.edit().putBoolean("biometricEnabled", enabled).apply()
    }

    override fun ensure() {
        if (!store().containsAlias(alias)) {
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            generator.initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256).build())
            generator.generateKeyPair()
            check(preferences.edit().clear().putString("deviceId", UUID.randomUUID().toString()).commit())
        } else if (preferences.getString("deviceId", null) == null) {
            check(preferences.edit().putString("deviceId", UUID.randomUUID().toString()).commit())
        }
    }
    override val deviceId: String get() = requireNotNull(preferences.getString("deviceId", null))
    override val publicKey: String get() = Base64.getEncoder().encodeToString(store().getCertificate(alias).publicKey.encoded)
    override fun sign(content: String): String = Signature.getInstance("SHA256withECDSA").run {
        initSign(store().getKey(alias, null) as PrivateKey)
        update(content.toByteArray(Charsets.UTF_8))
        Base64.getEncoder().encodeToString(sign())
    }
    override fun connection(): DesktopConnection? {
        if (!store().containsAlias(alias)) return null
        val origin = preferences.getString("origin", null) ?: return null
        val pin = preferences.getString("pin", null) ?: return null
        return runCatching { DesktopConnection(origin, pin) }.getOrNull()
    }
    override fun save(connection: DesktopConnection) {
        check(preferences.edit().putString("origin", connection.origin).putString("pin", connection.pin).commit())
    }
    override fun forget(): Unit = synchronized(sequenceLock) {
        store().deleteEntry(alias)
        store().deleteEntry(relayAlias)
        check(preferences.edit().clear().commit())
        RequestPolling.clearNotice(context, profile)
    }

    override fun remote(): RelaySettings? = readPrivate("remote", RelaySettings::parse)

    override fun saveRemote(value: RelaySettings?): Unit = synchronized(sequenceLock) {
        if (value == null) {
            clearRelayRecords()
            RequestPolling.clearNotice(context, profile)
            return@synchronized
        }
        val previous = remote()
        if (previous == value) { RequestPolling.schedule(context); return@synchronized }
        val changedRoom = previous?.room != value.room
        if (!store().containsAlias(relayAlias)) {
            val generator = javax.crypto.KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(KeyGenParameterSpec.Builder(relayAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generator.generateKey()
        }
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, store().getKey(relayAlias, null))
        val plain = value.json().toString().toByteArray(Charsets.UTF_8)
        try {
            val packed = cipher.iv + cipher.doFinal(plain)
            val edit = preferences.edit().putString("remote", Base64.getEncoder().encodeToString(packed))
            if (changedRoom) edit.remove("remoteSequence").remove("pendingDecision").remove("snapshot")
            check(edit.commit())
            RequestPolling.schedule(context)
            if (changedRoom) RequestPolling.refresh(context, queueAfterRunning = true)
        } finally { plain.fill(0) }
    }

    override fun remoteSequence(): Long = preferences.getLong("remoteSequence", 0)
    override fun acceptRemoteSequence(value: Long): Unit = synchronized(sequenceLock) {
        val current = remoteSequence()
        require(value >= current) { "Older remote snapshot" }
        if (value > current) check(preferences.edit().putLong("remoteSequence", value).commit())
    }

    override fun acceptRemoteSequence(room: String, value: Long): Unit = synchronized(sequenceLock) {
        check(remote()?.room == room) { "The connection changed during refresh" }
        acceptRemoteSequence(value)
    }

    internal fun clearRevokedRoom(room: String): Boolean = synchronized(sequenceLock) {
        if (remote()?.room != room) return@synchronized false
        saveRemote(null)
        true
    }

    internal fun cacheFromRoom(room: String, sequence: Long, snapshot: DesktopSnapshot): Boolean = synchronized(sequenceLock) {
        if (remote()?.room != room || remoteSequence() != sequence) return@synchronized false
        cache(snapshot)
        true
    }

    private fun writePrivate(name: String, value: org.json.JSONObject?): Unit = synchronized(sequenceLock) {
        if (value == null) { check(preferences.edit().remove(name).commit()); return@synchronized }
        if (!store().containsAlias(relayAlias)) {
            val generator = javax.crypto.KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(KeyGenParameterSpec.Builder(relayAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generator.generateKey()
        }
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, store().getKey(relayAlias, null))
        val plain = value.toString().toByteArray(Charsets.UTF_8)
        try { check(preferences.edit().putString(name, Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(plain))).commit()) }
        finally { plain.fill(0) }
    }

    private fun <T> readPrivate(name: String, parse: (org.json.JSONObject) -> T): T? = synchronized(sequenceLock) {
        val encoded = preferences.getString(name, null) ?: return@synchronized null
        try {
            val packed = Base64.getDecoder().decode(encoded)
            require(packed.size >= 28) { "Incomplete encrypted record" }
            val key = store().getKey(relayAlias, null) ?: throw UnrecoverableKeyException()
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key, javax.crypto.spec.GCMParameterSpec(128, packed, 0, 12))
            val plain = cipher.doFinal(packed, 12, packed.size - 12)
            try { parse(org.json.JSONObject(plain.toString(Charsets.UTF_8))) }
            finally { plain.fill(0) }
        } catch (error: Exception) {
            when (error) {
                is UnrecoverableKeyException, is KeyPermanentlyInvalidatedException -> {
                    store().deleteEntry(relayAlias)
                    clearRelayRecords()
                }
                is IllegalArgumentException, is AEADBadTagException, is JSONException -> {
                    if (name == "remote") clearRelayRecords()
                    else check(preferences.edit().remove(name).commit())
                }
                else -> throw error
            }
            null
        }
    }

    private fun clearRelayRecords() {
        check(preferences.edit().remove("remote").remove("remoteSequence")
            .remove("snapshot").remove("pendingDecision").commit())
    }
    override fun cache(value: DesktopSnapshot?) {
        writePrivate("snapshot", value?.cacheJson())
        com.kvieta.companion.widget.KvietaAppWidgetProvider.updateAll(context)
    }
    override fun cached(): DesktopSnapshot? = readPrivate("snapshot", DesktopClient::parseSnapshot)
    override fun pendingDecision(): PendingDecision? = readPrivate("pendingDecision", PendingDecision::parse)
    override fun saveDecision(value: PendingDecision?) = writePrivate("pendingDecision", value?.json())
}
