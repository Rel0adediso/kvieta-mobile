package com.kvieta.companion.connection

import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class MobileUpdateInfo(
    val isAvailable: Boolean,
    val latestVersionName: String,
    val releaseUrl: String,
    val apkDownloadUrl: String?
)

object MobileUpdateChecker {
    private const val GITHUB_API_URL = "https://api.github.com/repos/Rel0adediso/kvieta-mobile/releases/latest"
    private const val RELEASE_PAGE = "https://github.com/Rel0adediso/kvieta-mobile/releases"
    private const val RELEASE_PATH = "/Rel0adediso/kvieta-mobile/releases"

    fun checkForUpdate(currentVersionName: String): MobileUpdateInfo? = try {
        val connection = URL(GITHUB_API_URL).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "Kvieta-Mobile/$currentVersionName")
            connection.setRequestProperty("Accept", "application/vnd.github.v3+json")
            if (connection.responseCode != 200) null else {
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                parseRelease(JSONObject(body), currentVersionName)
            }
        } finally {
            connection.disconnect()
        }
    } catch (_: Exception) {
        null
    }

    internal fun parseRelease(json: JSONObject, currentVersionName: String): MobileUpdateInfo? {
        val tag = json.optString("tag_name")
        if (!tag.matches(Regex("[A-Za-z0-9._-]{1,80}")) || tag == "." || tag == "..") return null
        val releaseUrl = json.optString("html_url").takeIf { trustedPath(it) == "$RELEASE_PATH/tag/$tag" }
            ?: RELEASE_PAGE
        val assets = json.optJSONArray("assets")
        val apkUrl = assets?.let {
            (0 until it.length()).asSequence().mapNotNull(it::optJSONObject).firstNotNullOfOrNull { asset ->
                val name = asset.optString("name")
                val url = asset.optString("browser_download_url")
                url.takeIf {
                    name.matches(Regex("[A-Za-z0-9._-]{1,120}\\.apk", RegexOption.IGNORE_CASE)) &&
                        trustedPath(url) == "$RELEASE_PATH/download/$tag/$name"
                }
            }
        }
        return MobileUpdateInfo(isRemoteNewer(currentVersionName, tag), tag, releaseUrl, apkUrl)
    }

    private fun trustedPath(value: String): String? = runCatching {
        java.net.URI(value).takeIf {
            it.scheme == "https" && it.host.equals("github.com", ignoreCase = true) &&
                it.rawUserInfo == null && it.port == -1 && it.rawQuery == null && it.rawFragment == null
        }?.rawPath
    }.getOrNull()

    fun isRemoteNewer(local: String, remote: String): Boolean {
        if (local.equals(remote, ignoreCase = true)) return false
        val normLocal = normalizeVersion(local)
        val normRemote = normalizeVersion(remote)
        if (normLocal.equals(normRemote, ignoreCase = true)) return false
        val localNum = extractNumbers(normLocal)
        val remoteNum = extractNumbers(normRemote)
        for (i in 0 until maxOf(localNum.size, remoteNum.size)) {
            val l = localNum.getOrElse(i) { 0 }
            val r = remoteNum.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    private fun normalizeVersion(v: String): String {
        var s = v.trim().lowercase()
        if (s.startsWith("v")) s = s.substring(1)
        val alphaMatch = Regex("""(?:.*-)?alpha[-.]?([\d.]+)""").find(s)
        if (alphaMatch != null) {
            return alphaMatch.groupValues[1]
        }
        return s.replace(Regex("""^[^\d]+"""), "")
    }

    private fun extractNumbers(s: String): List<Int> {
        val matches = Regex("\\d+").findAll(s)
        return matches.map { it.value.toIntOrNull() ?: 0 }.toList()
    }
}
