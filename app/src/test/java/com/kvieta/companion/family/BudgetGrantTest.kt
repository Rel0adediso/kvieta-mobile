package com.kvieta.companion.family

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class BudgetGrantTest {
    private val id = "e".repeat(32)
    private val start = 1_790_000_000L
    private val end = start + 86_400L

    @Test fun signedBudgetIsBoundToPhoneSignerAndExactWindow() {
        val key = signingKey()
        val body = JSONObject().put("version", 1).put("day", "2026-09-22")
            .put("startsAt", start).put("endsAt", end).put("phoneId", id)
            .put("totalMinutes", 60).put("phoneMinutes", 20).put("apps", JSONArray(listOf("com.example.game")))
        val code = sign(BudgetGrant.PREFIX, body, key)
        val (grant, pinned) = BudgetGrant.verify(code, id, null)
        assertEquals(40, grant.computerMinutes)
        assertFalse(grant.canReserve(60, 0, start - 1))
        assertFalse(grant.canReserve(60, 0, end - 59))
        assertTrue(grant.canReserve(60, 1140, end - 60))
        assertFalse(grant.canReserve(60, 1200, end - 60))
        assertFalse(grant.canReserve(60, 0, end))
        assertThrows(IllegalArgumentException::class.java) { BudgetGrant.verify(code, "f".repeat(32), pinned) }
        assertThrows(IllegalArgumentException::class.java) {
            BudgetGrant.verify(sign(BudgetGrant.PREFIX, body, signingKey()), id, pinned)
        }
    }

    @Test fun releaseMustBeSignedByTheSamePcAndExpires() {
        val key = signingKey()
        val pinned = base64(key.public.encoded)
        val body = JSONObject().put("version", 1).put("type", "release").put("phoneId", id)
            .put("issuedAt", start).put("expiresAt", start + 600)
        val code = sign(BudgetGrant.RELEASE_PREFIX, body, key)
        BudgetGrant.verifyRelease(code, id, pinned, start + 1)
        assertThrows(IllegalArgumentException::class.java) { BudgetGrant.verifyRelease(code, id, pinned, start + 600) }
        assertThrows(IllegalArgumentException::class.java) { BudgetGrant.verifyRelease(code, id, base64(signingKey().public.encoded), start + 1) }
    }

    private fun signingKey(): KeyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()

    private fun sign(prefix: String, data: JSONObject, key: KeyPair): String {
        val body = data.toString().toByteArray(Charsets.UTF_8)
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(key.private)
            update(body)
            sign()
        }
        return prefix + listOf(key.public.encoded, body, signature).joinToString(".") { base64(it) }
    }

    private fun base64(data: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(data)
}
