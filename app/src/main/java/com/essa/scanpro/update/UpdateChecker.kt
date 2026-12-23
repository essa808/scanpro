package com.essa.scanpro.update

import org.json.JSONObject

data class UpdateInfo(
    val versionName: String,
    val downloadUrl: String,
    val notes: String,
)

object UpdateChecker {

    const val LATEST_RELEASE_URL = "https://api.github.com/repos/essa808/scanpro/releases/latest"
    const val ASSET_NAME = "ScanPro.apk"

    fun isNewer(remoteVersion: String, currentVersion: String): Boolean {
        val remote = versionParts(remoteVersion)
        val current = versionParts(currentVersion)
        for (i in 0 until maxOf(remote.size, current.size)) {
            val r = remote.getOrElse(i) { 0 }
            val c = current.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    fun parseRelease(json: String, currentVersion: String): UpdateInfo? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (root.optBoolean("draft") || root.optBoolean("prerelease")) return null
        val tag = root.optString("tag_name")
        if (tag.isEmpty() || !isNewer(tag, currentVersion)) return null
        val assets = root.optJSONArray("assets") ?: return null
        var downloadUrl: String? = null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            if (asset.optString("name") == ASSET_NAME) {
                val url = asset.optString("browser_download_url")
                if (url.isNotEmpty()) downloadUrl = url
            }
        }
        val url = downloadUrl ?: return null
        return UpdateInfo(
            versionName = tag.trim().removePrefix("v").removePrefix("V"),
            downloadUrl = url,
            notes = root.optString("body").trim()
        )
    }

    private fun versionParts(version: String): List<Int> =
        version.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .split('.')
            .map { it.toIntOrNull() ?: 0 }
}
