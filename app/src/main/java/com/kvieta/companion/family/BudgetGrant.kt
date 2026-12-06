package com.kvieta.companion.family

import com.kvieta.companion.connection.RelaySettings
import org.json.JSONObject
import java.security.KeyFactory
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import java.time.LocalDate
import java.util.Base64

internal data class BudgetGrant(
    val day: LocalDate,
    val startsAt: Long,
    val endsAt: Long,
    val phoneId: String,
    val totalMinutes: Int,
    val phoneMinutes: Int,
    val apps: List<String>,
) {
    val computerMinutes get() = totalMinutes - phoneMinutes
    fun covers(now: Long) = now in startsAt until endsAt
    fun remainingSeconds(spent: Long) = (phoneMinutes * 60L - spent).coerceAtLeast(0)
    fun canReserve(seconds: Long, spent: Long, now: Long) =
        seconds > 0 && covers(now) && seconds <= remainingSeconds(spent) && seconds <= endsAt - now

    companion object {
        const val PREFIX = "KVIETA-BUDGET1."
        const val WEEK_PREFIX = "KVIETA-BUDGET-WEEK1."
        const val RELEASE_PREFIX = "KVIETA-BUDGET-END1."
        private val appName = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

        fun verify(code: String, phoneId: String, trustedSigner: String?): Pair<BudgetGrant, String> {
            val (value, signer) = signedBody(code, PREFIX, trustedSigner)
            val apps = value.getJSONArray("apps")
            require(value.getInt("version") == 1 && apps.length() in 1..12)
            val budget = BudgetGrant(LocalDate.parse(value.getString("day")), value.getLong("startsAt"),
                value.getLong("endsAt"), value.getString("phoneId"), value.getInt("totalMinutes"),
                value.getInt("phoneMinutes"), List(apps.length()) { apps.getString(it) })
            validate(budget, phoneId)
            return budget to signer
        }

        fun verifyAllocations(code: String, phoneId: String, trustedSigner: String?): Pair<List<BudgetGrant>, String> {
            if (!code.trim().startsWith(WEEK_PREFIX)) {
                val (day, signer) = verify(code, phoneId, trustedSigner)
                return listOf(day) to signer
            }
            val (value, signer) = signedBody(code, WEEK_PREFIX, trustedSigner)
            val appList = value.getJSONArray("apps")
            val days = value.getJSONArray("days")
            require(value.getInt("version") == 1 && appList.length() in 1..12 && days.length() == 7)
            val apps = List(appList.length()) { appList.getString(it) }
            val id = value.getString("phoneId")
            val allocations = List(days.length()) { index ->
                val day = days.getJSONArray(index)
                require(day.length() == 5)
                BudgetGrant(LocalDate.parse(day.getString(0)), day.getLong(1), day.getLong(2), id,
                    day.getInt(3), day.getInt(4), apps).also { validate(it, phoneId) }
            }
            require(allocations.zipWithNext().all { (left, right) ->
                left.day.plusDays(1) == right.day && left.endsAt == right.startsAt
            })
            return allocations to signer
        }

        fun delivery(code: String, signer: String): RelaySettings? {
            if (!code.trim().startsWith(WEEK_PREFIX)) return null
            val body = signedBody(code, WEEK_PREFIX, signer).first
            return body.optJSONObject("delivery")?.let { entry ->
                RelaySettings(RelaySettings.ORIGIN, entry.getString("room"), entry.getString("readToken"),
                    entry.getString("key"))
            }
        }

        private fun validate(budget: BudgetGrant, phoneId: String) {
            require(budget.phoneId == phoneId && budget.phoneId.matches(Regex("[a-f0-9]{32}")))
            require(budget.startsAt > 0 && budget.endsAt > budget.startsAt &&
                budget.endsAt - budget.startsAt in 79_200L..93_600L)
            require(budget.totalMinutes in 1..1440 && budget.phoneMinutes in 1..budget.totalMinutes)
            require(budget.apps.distinct() == budget.apps && budget.apps.all { it.length <= 100 && appName.matches(it) })
        }

        fun verifyRelease(code: String, phoneId: String, trustedSigner: String, now: Long) {
            val value = signedBody(code, RELEASE_PREFIX, trustedSigner).first
            val issuedAt = value.getLong("issuedAt")
            val expiresAt = value.getLong("expiresAt")
            require(value.getInt("version") == 1 && value.getString("type") == "release" &&
                value.getString("phoneId") == phoneId && issuedAt <= now + 30 &&
                now < expiresAt && expiresAt - issuedAt in 1..600)
        }

        private fun signedBody(code: String, prefix: String, trustedSigner: String?): Pair<JSONObject, String> {
            val input = code.trim()
            require(input.startsWith(prefix) && input.length <= 2800)
            val parts = input.split('.', limit = 5)
            require(parts.size == 4 && (trustedSigner == null || trustedSigner == parts[1]))
            val decoder = Base64.getUrlDecoder()
            val publicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decoder.decode(parts[1]))) as ECPublicKey
            require(publicKey.params.curve.field.fieldSize == 256)
            val body = decoder.decode(parts[2])
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey)
            verifier.update(body)
            require(verifier.verify(decoder.decode(parts[3])))
            return JSONObject(body.toString(Charsets.UTF_8)) to parts[1]
        }
    }
}
