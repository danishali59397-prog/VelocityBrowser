package com.velocity.browser.browser

import androidx.compose.runtime.Immutable
import com.velocity.browser.downloader.HttpClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

@Immutable
data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val apkUrl: String,
    val releaseNotes: String,
    val releasePageUrl: String
)

/**
 * Checks GitHub Releases API for newer Velocity Browser builds and downloads updates
 * directly through our SegmentedDownloadEngine for zero-reinstall upgrades.
 */
object AppUpdateManager {

    const val DEFAULT_RELEASE_API_URL =
        "https://api.github.com/repos/danishali59397-prog/VelocityBrowser/releases/latest"

    private val VERSION_CODE_MARKER = Regex("<!--\\s*versionCode:(\\d+)\\s*-->", RegexOption.IGNORE_CASE)
    private val SEMVER_REGEX = Regex("v?(\\d+)\\.(\\d+)(?:\\.(\\d+))?")

    suspend fun checkForUpdate(
        apiUrl: String = DEFAULT_RELEASE_API_URL,
        installedVersionCode: Int,
        installedVersionName: String
    ): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(apiUrl.trim())
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "VelocityBrowser/$installedVersionName")
                .get()
                .build()

            HttpClientProvider.probeClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Update check failed (HTTP ${response.code})")
                }
                val body = response.body?.string().orEmpty()
                val info = parseReleaseJson(body) ?: return@use null
                if (isNewerVersion(info, installedVersionCode, installedVersionName)) info else null
            }
        }
    }

    /**
     * Pure Kotlin parser for GitHub `/releases/latest` JSON payload.
     */
    fun parseReleaseJson(json: String): UpdateInfo? {
        if (json.isBlank()) return null
        return runCatching {
            val obj = JSONObject(json)
            val tag = obj.optString("tag_name").trim()
            val name = obj.optString("name").trim().ifBlank { tag }
            val body = obj.optString("body").orEmpty()
            val htmlUrl = obj.optString("html_url").orEmpty()

            val assets = obj.optJSONArray("assets")
            var apkUrl: String? = null
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val assetName = asset.optString("name").lowercase()
                    if (assetName.endsWith(".apk")) {
                        apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                        break
                    }
                }
            }
            if (apkUrl.isNullOrBlank()) return@runCatching null

            val markerCode = VERSION_CODE_MARKER.find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val versionMatch = SEMVER_REGEX.find(name) ?: SEMVER_REGEX.find(tag)
            val versionName = versionMatch?.value?.removePrefix("v") ?: name.ifBlank { tag }

            UpdateInfo(
                versionName = versionName,
                versionCode = markerCode,
                apkUrl = apkUrl,
                releaseNotes = body.replace(VERSION_CODE_MARKER, "").trim().take(400),
                releasePageUrl = htmlUrl
            )
        }.getOrNull()
    }

    /**
     * Prefers explicit `versionCode` marker embedded in release notes; falls back to semver comparison.
     */
    fun isNewerVersion(
        remote: UpdateInfo,
        installedVersionCode: Int,
        installedVersionName: String
    ): Boolean {
        if (remote.versionCode > 0) {
            return remote.versionCode > installedVersionCode
        }
        return compareSemver(remote.versionName, installedVersionName) > 0
    }

    fun compareSemver(a: String, b: String): Int {
        val partsA = parseSemverParts(a)
        val partsB = parseSemverParts(b)
        for (i in 0..2) {
            val diff = partsA[i].compareTo(partsB[i])
            if (diff != 0) return diff
        }
        return 0
    }

    private fun parseSemverParts(version: String): IntArray {
        val m = SEMVER_REGEX.find(version.trim()) ?: return intArrayOf(0, 0, 0)
        return intArrayOf(
            m.groupValues[1].toIntOrNull() ?: 0,
            m.groupValues[2].toIntOrNull() ?: 0,
            m.groupValues.getOrNull(3)?.toIntOrNull() ?: 0
        )
    }
}
