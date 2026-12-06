package com.kvieta.companion.connection

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class MobileUpdateCheckerTest {
    @Test
    fun untrustedReleaseLinksFallBackToOfficialPageAndAsset() {
        val official = "https://github.com/Rel0adediso/kvieta-mobile/releases"
        val asset = "$official/download/alpha-1.4/app-release.apk"
        val data = JSONObject().put("tag_name", "alpha-1.4")
            .put("html_url", "https://example.test/releases/tag/alpha-1.4")
            .put("assets", JSONArray()
                .put(JSONObject().put("name", "app-release.apk").put("browser_download_url", "https://example.test/app-release.apk"))
                .put(JSONObject().put("name", "app-release.apk").put("browser_download_url", asset)))
        val update = requireNotNull(MobileUpdateChecker.parseRelease(data, "alpha-1.3"))
        assertEquals(official, update.releaseUrl)
        assertEquals(asset, update.apkDownloadUrl)
        data.remove("assets")
        assertNull(MobileUpdateChecker.parseRelease(data, "alpha-1.3")?.apkDownloadUrl)
    }

    @Test
    fun sameVersionIsNotRemoteNewer() {
        assertFalse(MobileUpdateChecker.isRemoteNewer("1.0.0-alpha1.3", "alpha-1.3"))
        assertFalse(MobileUpdateChecker.isRemoteNewer("1.0.0-alpha1.3", "alpha1.3"))
        assertFalse(MobileUpdateChecker.isRemoteNewer("alpha-1.3", "alpha-1.3"))
        assertFalse(MobileUpdateChecker.isRemoteNewer("1.0.0-alpha1.3", "1.0.0-alpha1.3"))
    }

    @Test
    fun remoteNewerAlphaDetected() {
        assertTrue(MobileUpdateChecker.isRemoteNewer("1.0.0-alpha1.3", "alpha-1.4"))
        assertTrue(MobileUpdateChecker.isRemoteNewer("1.0.0-alpha1.3", "alpha-2.0"))
        assertTrue(MobileUpdateChecker.isRemoteNewer("alpha-1.3", "alpha-1.4"))
        assertTrue(MobileUpdateChecker.isRemoteNewer("1.0.0-alpha1.3", "v1.0.0-alpha1.4"))
    }

    @Test
    fun localNewerIsNotRemoteNewer() {
        assertFalse(MobileUpdateChecker.isRemoteNewer("1.0.0-alpha1.4", "alpha-1.3"))
        assertFalse(MobileUpdateChecker.isRemoteNewer("alpha-2.0", "alpha-1.9"))
        assertFalse(MobileUpdateChecker.isRemoteNewer("1.0.0-alpha2.0", "alpha-1.9"))
    }

    @Test
    fun semverComparisonWorks() {
        assertTrue(MobileUpdateChecker.isRemoteNewer("1.0.0", "1.0.1"))
        assertFalse(MobileUpdateChecker.isRemoteNewer("1.0.1", "1.0.0"))
        assertFalse(MobileUpdateChecker.isRemoteNewer("1.0.0", "1.0.0"))
    }
}
