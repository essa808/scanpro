package com.essa.scanpro.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun newerPatchIsDetected() {
        assertTrue(UpdateChecker.isNewer("v1.0.1", "1.0.0"))
        assertTrue(UpdateChecker.isNewer("1.0.10", "1.0.9"))
        assertTrue(UpdateChecker.isNewer("v1.1", "1.0.9"))
        assertTrue(UpdateChecker.isNewer("v2.0.0", "1.99.99"))
    }

    @Test
    fun sameOrOlderIsNotAnUpdate() {
        assertFalse(UpdateChecker.isNewer("v1.0.0", "1.0.0"))
        assertFalse(UpdateChecker.isNewer("1.0.0", "1.0.1"))
        assertFalse(UpdateChecker.isNewer("v0.9.9", "1.0.0"))
    }

    @Test
    fun parsesReleaseWithScanProAsset() {
        val json = """
            {
              "tag_name": "v1.0.1",
              "body": "تحديث تلقائي",
              "draft": false,
              "prerelease": false,
              "assets": [
                {"name": "notes.txt", "browser_download_url": "https://example.com/notes.txt"},
                {"name": "ScanPro.apk", "browser_download_url": "https://example.com/ScanPro.apk"}
              ]
            }
        """.trimIndent()

        val info = UpdateChecker.parseRelease(json, "1.0.0")

        assertEquals("1.0.1", info?.versionName)
        assertEquals("https://example.com/ScanPro.apk", info?.downloadUrl)
        assertEquals("تحديث تلقائي", info?.notes)
    }

    @Test
    fun ignoresDraftPrereleaseAndSameVersion() {
        val base = """
            {
              "tag_name": "v1.0.1",
              "draft": DRAFT,
              "prerelease": PRE,
              "assets": [{"name": "ScanPro.apk", "browser_download_url": "https://example.com/ScanPro.apk"}]
            }
        """
        assertNull(UpdateChecker.parseRelease(base.replace("DRAFT", "true").replace("PRE", "false"), "1.0.0"))
        assertNull(UpdateChecker.parseRelease(base.replace("DRAFT", "false").replace("PRE", "true"), "1.0.0"))
        assertNull(UpdateChecker.parseRelease(base.replace("DRAFT", "false").replace("PRE", "false"), "1.0.1"))
    }

    @Test
    fun missingApkAssetIsNotAnUpdate() {
        val json = """
            {
              "tag_name": "v2.0.0",
              "draft": false,
              "prerelease": false,
              "assets": [{"name": "source.zip", "browser_download_url": "https://example.com/source.zip"}]
            }
        """
        assertNull(UpdateChecker.parseRelease(json, "1.0.0"))
    }
}
