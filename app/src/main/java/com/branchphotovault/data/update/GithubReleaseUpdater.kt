package com.branchphotovault.data.update

import android.content.Context
import com.branchphotovault.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class KeeperRelease(
    val tag: String,
    val title: String,
    val notes: String,
    val apkUrl: String,
    val sha256: String,
    val size: Long,
    val newer: Boolean
)

class GithubReleaseUpdater(private val context: Context) {
    suspend fun latest(includeBeta: Boolean = false): KeeperRelease = withContext(Dispatchers.IO) {
        val endpoint = if (includeBeta) API.removeSuffix("/latest") + "?per_page=30" else API
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 15000
            setRequestProperty("User-Agent", "ImageKeeper-Android")
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            if (connection.responseCode != 200)
                error("GitHub API ตอบกลับ HTTP " + connection.responseCode)
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            if (!includeBeta) parseRelease(body, BuildConfig.VERSION_NAME)
            else {
                val list = org.json.JSONArray(body)
                val newest = (0 until list.length()).map { list.getJSONObject(it) }
                    .filter { item ->
                        val tag = item.optString("tag_name")
                        !item.optBoolean("draft") && versionPattern.matches(tag) &&
                            item.optBoolean("prerelease") == tag.contains("-beta.")
                    }.maxWithOrNull(Comparator { a,b -> compareVersions(a.getString("tag_name"),b.getString("tag_name")) })
                    ?: error("ไม่พบรุ่นที่ดาวน์โหลดได้")
                parseRelease(newest.toString(), BuildConfig.VERSION_NAME, true)
            }
        } finally { connection.disconnect() }
    }

    companion object {
        private val versionPattern = Regex("v?\\d+\\.\\d+\\.\\d+(?:-beta\\.\\d+)?")
        fun shouldDiscardPending(savedTag: String, latestTag: String, sameAsset: Boolean): Boolean {
            val order = compareVersions(latestTag, savedTag)
            return order > 0 || (order == 0 && !sameAsset)
        }
        /** Separate parser allows security testing without a network connection. */
        fun parseRelease(jsonText: String, currentVersion: String, includeBeta: Boolean = false): KeeperRelease {
            val json = JSONObject(jsonText)
            if ((!includeBeta && json.optBoolean("prerelease")) || json.optBoolean("draft"))
                error("ไม่พบ Stable Release")
            val tag = json.getString("tag_name")
            if (!tag.matches(Regex("v?\\d+\\.\\d+\\.\\d+(?:-beta\\.\\d+)?")) ||
                json.optBoolean("prerelease") != tag.contains("-beta."))
                error("เลขเวอร์ชันไม่ถูกต้อง")
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length())
                .map { assets.getJSONObject(it) }
                .firstOrNull {
                    it.optString("name").startsWith("ImageKeeper", true) &&
                        it.optString("name").endsWith(".apk", true)
                } ?: error("Release ล่าสุดไม่มี APK")
            val url = apk.getString("browser_download_url")
            if (url != "https://github.com/surakiatforwork-art/Image_Keeper/releases/download/$tag/" + apk.getString("name"))
                error("แหล่งดาวน์โหลดไม่ถูกต้อง")
            val sha = apk.optString("digest").removePrefix("sha256:").lowercase()
            if (!sha.matches(Regex("[0-9a-f]{64}")))
                error("Release ไม่ได้ระบุ SHA-256")
            require(apk.optLong("size") in 1024L..(1024L * 1024 * 1024)) { "ขนาด APK ไม่ถูกต้อง" }
            return KeeperRelease(
                tag, json.optString("name").ifBlank { tag },
                json.optString("body").take(5000), url, sha, apk.optLong("size"),
                compareVersions(tag, currentVersion) > 0
            )
        }

        const val API = "https://api.github.com/repos/surakiatforwork-art/Image_Keeper/releases/latest"
        private const val FILE_NAME = "ImageKeeper_official_update.apk"
        fun compareVersions(remote: String, current: String): Int {
            fun parts(s: String): List<Int>? {
                val t = s.removePrefix("v").substringBefore("-").substringBefore("+").split(".")
                if (t.size != 3) return null
                return t.map { it.toIntOrNull() ?: return null }
            }
            val a = parts(remote) ?: return 0
            val b = parts(current) ?: return 0
            for (i in 0..2) if (a[i] != b[i]) return a[i].compareTo(b[i])
            // A stable version is newer than a prerelease of the same base version.
            val remotePre = remote.substringBefore("+").contains('-')
            val currentPre = current.substringBefore("+").contains('-')
            if (remotePre != currentPre) return if (remotePre) -1 else 1
            if (remotePre) {
                val x = remote.substringBefore("+").substringAfter("-beta.", "").toIntOrNull() ?: return 0
                val y = current.substringBefore("+").substringAfter("-beta.", "").toIntOrNull() ?: return 0
                return x.compareTo(y)
            }
            return 0
        }
    }
}
