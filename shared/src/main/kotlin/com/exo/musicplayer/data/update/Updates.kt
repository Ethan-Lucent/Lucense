package com.exo.musicplayer.data.update

import com.exo.musicplayer.data.net.Http
import org.json.JSONArray
import java.net.Proxy

/** The newest build published on GitHub, and whether this one is behind it. */
object Updates {

    data class Release(val version: String, val url: String)

    data class Asset(
        val name: String,
        val url: String,
        val size: Long,
        val sha256: String?
    )

    data class DetailedRelease(
        val version: String,
        val url: String,
        val notes: String,
        val assets: List<Asset>
    ) {
        val legacy: Release get() = Release(version, url)
    }

    /**
     * Every release, newest first, rather than /releases/latest: these builds go
     * out as pre-releases, which that endpoint leaves out entirely.
     */
    const val REPOSITORY = "Ethan-Lucent/Lucense"

    const val RELEASES = "https://api.github.com/repos/$REPOSITORY/releases?per_page=5"

    private val TAG = Regex("\"tag_name\"\\s*:\\s*\"v?([0-9]+(?:\\.[0-9]+)*)\"")
    private val TAG_VALUE = Regex("v?([0-9]+(?:\\.[0-9]+)*)")
    private val PAGE = Regex("\"html_url\"\\s*:\\s*\"(https://github\\.com/[^\"]*/releases/tag/[^\"]+)\"")
    private val SHA256_DIGEST = Regex("sha256:([0-9a-fA-F]{64})")
    private val SHA256SUM_LINE = Regex("^([0-9a-fA-F]{64})\\s+\\*?(.+)$")
    private val KNOWN_ANDROID_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

    fun newest(): Release? {
        val body = Http.get(RELEASES, mapOf("Accept" to "application/vnd.github+json")) ?: return null
        parseDetailed(body)?.let { return it.legacy }
        val version = TAG.find(body)?.groupValues?.get(1) ?: return null
        val page = PAGE.find(body)?.groupValues?.get(1)
            ?: "https://github.com/$REPOSITORY/releases"
        return Release(version, page)
    }

    fun newestDetailed(proxy: Proxy? = null): DetailedRelease? {
        val body = Http.get(RELEASES, mapOf("Accept" to "application/vnd.github+json"), proxy = proxy) ?: return null
        return parseDetailed(body)
    }

    fun parseDetailed(body: String): DetailedRelease? = runCatching {
        val releases = JSONArray(body)
        for (i in 0 until releases.length()) {
            val release = releases.optJSONObject(i) ?: continue
            if (release.optBoolean("draft", false)) continue
            val version = TAG_VALUE.matchEntire(release.optString("tag_name").trim())?.groupValues?.get(1)
                ?: continue
            val page = release.optString("html_url")
                .takeIf { it.startsWith("https://github.com/") }
                ?: "https://github.com/$REPOSITORY/releases"
            val notes = release.optString("body").trim()
            val rawAssets = release.optJSONArray("assets") ?: JSONArray()
            val assets = (0 until rawAssets.length()).mapNotNull { index ->
                val obj = rawAssets.optJSONObject(index) ?: return@mapNotNull null
                val name = obj.optString("name")
                val url = obj.optString("browser_download_url")
                if (name.isEmpty() || url.isEmpty()) return@mapNotNull null
                val digest = SHA256_DIGEST.matchEntire(obj.optString("digest").trim())
                    ?.groupValues?.get(1)?.lowercase()
                Asset(name = name, url = url, size = obj.optLong("size", -1L), sha256 = digest)
            }
            return@runCatching DetailedRelease(version, page, notes, assets)
        }
        null
    }.getOrNull()

    /** Picks the matching ABI APK or universal APK for Android; never picks a wrong-ABI binary. */
    fun selectAndroidApk(assets: List<Asset>, supportedAbis: List<String>): Asset? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null

        for (abi in supportedAbis) {
            val normalized = abi.trim().lowercase()
            if (normalized.isEmpty()) continue
            apks.firstOrNull { it.name.equals("lucense-$normalized-release.apk", ignoreCase = true) }
                ?.let { return it }
            apks.firstOrNull {
                val lower = it.name.lowercase()
                lower.endsWith("-$normalized-release.apk") || lower.endsWith("-$normalized.apk")
            }?.let { return it }
        }

        apks.firstOrNull { it.name.equals("lucense-universal-release.apk", ignoreCase = true) }
            ?.let { return it }
        apks.firstOrNull { it.name.contains("universal", ignoreCase = true) }
            ?.let { return it }
        return apks.firstOrNull { asset ->
            val lower = asset.name.lowercase()
            KNOWN_ANDROID_ABIS.none { abi -> lower.contains(abi) }
        }
    }

    /** Parses GNU `sha256sum` output (`<hex>  <file>` or `<hex> *<file>`) into lowercase filename -> hex. */
    fun parseSha256Sums(body: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for (rawLine in body.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val match = SHA256SUM_LINE.matchEntire(line) ?: continue
            val digest = match.groupValues[1].lowercase()
            val fileName = match.groupValues[2].trim().substringAfterLast('/').substringAfterLast('\\').lowercase()
            if (fileName.isNotEmpty()) {
                result[fileName] = digest
            }
        }
        return result
    }

    /** Returns the highest-priority checksum manifest asset published alongside Android APKs. */
    fun findAndroidChecksumsAsset(assets: List<Asset>): Asset? {
        val priority = listOf("sha256sums-android", "sha256sums-android.txt", "sha256sums")
        for (candidate in priority) {
            assets.firstOrNull { it.name.equals(candidate, ignoreCase = true) }?.let { return it }
        }
        return null
    }

    /**
     * Ensures [asset] has a SHA-256 digest by falling back to a published `SHA256SUMS-android`
     * or `SHA256SUMS` asset on the same Lucense GitHub release when GitHub omits `asset.digest`.
     */
    fun resolveAssetSha256(asset: Asset, allAssets: List<Asset>, proxy: Proxy? = null): Asset {
        if (asset.sha256 != null) return asset
        val sumsAsset = findAndroidChecksumsAsset(allAssets) ?: return asset
        if (!sumsAsset.url.startsWith("https://github.com/$REPOSITORY/releases/download/")) return asset
        val body = runCatching { Http.get(sumsAsset.url, proxy = proxy) }.getOrNull() ?: return asset
        val parsed = parseSha256Sums(body)
        val digest = parsed[asset.name.lowercase()] ?: return asset
        return asset.copy(sha256 = digest)
    }

    /**
     * Compared number by number, so 1.20.0 is newer than 1.9.3 where a string
     * comparison would have it the other way about. A build whose version is not
     * a number - a developer build - is never told it is behind.
     */
    fun isNewer(candidate: String, current: String): Boolean {
        val theirs = candidate.split(".").mapNotNull { it.toIntOrNull() }
        val ours = current.split(".").mapNotNull { it.toIntOrNull() }
        if (theirs.isEmpty() || ours.isEmpty()) return false
        for (index in 0 until maxOf(theirs.size, ours.size)) {
            val a = theirs.getOrElse(index) { 0 }
            val b = ours.getOrElse(index) { 0 }
            if (a != b) return a > b
        }
        return false
    }
}
